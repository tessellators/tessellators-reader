# Builds, signs and checks the release for reader.version, then drafts it on GitHub for a person to publish.
#   .\scripts\release.ps1           needs the pushed tag v<version>
#   .\scripts\release.ps1 -DryRun   everything except the release
# The key and its password come from signing\, which git ignores. Back that folder up: without it no new
# version can update an installed app.
param([switch]$DryRun)
. "$PSScriptRoot\common.ps1"

$repo = "tessellators/tessellators-reader"
$app = "com.tessellators.reader"
# Public. Installed apps accept updates only with this certificate.
$certificate = "aaf494200bfcee6abc3eea6e95cbeeeba3b51e8d4f3f9680f2682b93839ad225"
$utf8 = New-Object Text.UTF8Encoding $false

if ((Get-Content "$root\gradle.properties" -Raw) -notmatch '(?m)^reader\.version=(\S+)') { throw "No reader.version" }
$version = $Matches[1]
$tag = "v$version"
$key = "$root\signing\tessellators-reader-release.jks"
$password = "$root\signing\password.txt"
foreach ($file in $key, $password) { if (-not (Test-Path $file)) { throw "$file is missing. Restore the backup, never make a new key." } }

$release = $null
if (-not $DryRun) {
    # The list, not "gh release view": a failed look-up must not pass for "there is none".
    $list = gh api "repos/$repo/releases?per_page=100"
    if ($LASTEXITCODE -ne 0) { throw "Can't list the releases" }
    $release = ($list | ConvertFrom-Json) | Where-Object { $_.tag_name -eq $tag }
    if ($release -and -not $release.draft) { throw "$tag is published. Fix mistakes with a new version." }
}

$work = Join-Path ([IO.Path]::GetTempPath()) "reader-$tag-$([guid]::NewGuid().ToString('N').Substring(0, 8))"
$source = "$work\source"
$dist = "$work\dist"
New-Item -ItemType Directory $dist | Out-Null

# From the sources of the tag alone: no cache, and no daemon that keeps the password or locks the folder.
function Invoke-Gradle([string]$What, [string[]]$Tasks) {
    Invoke-Tool $What { .\gradlew.bat --no-daemon --no-build-cache --no-configuration-cache @Tasks }
}

try {
    # Line ends as in git: some of these files end up in the app.
    Invoke-Tool "Clone $tag" {
        git -c advice.detachedHead=false clone --quiet --depth 1 --branch $tag -c core.autocrlf=false "https://github.com/$repo.git" $source
    }
    if ((Get-Content "$source\gradle.properties" -Raw) -notmatch "(?m)^reader\.version=$([regex]::Escape($version))\s*$") {
        throw "$tag does not match reader.version in its sources"
    }
    $changes = [IO.File]::ReadAllText("$source\CHANGELOG.md") -replace "`r", ""
    if ($changes -notmatch "(?ms)^## \[$([regex]::Escape($version))\][^\n]*\n(.*?)(?=^## \[|\z)") { throw "CHANGELOG.md has no section for $version" }
    [IO.File]::WriteAllText("$work\notes.md", "## What's new`n`n$($Matches[1].Trim())`n", $utf8)

    Push-Location $source
    try {
        Invoke-Gradle "Unit tests and lint" "testDebugUnitTest", "lintRelease"
        try {
            $env:READER_KEYSTORE_FILE = $key
            $env:READER_KEYSTORE_PASSWORD = [IO.File]::ReadAllText($password).Trim()
            $env:READER_KEY_ALIAS = "reader"
            $env:READER_KEY_PASSWORD = $env:READER_KEYSTORE_PASSWORD
            Invoke-Gradle "Signed release APK" "assembleRelease"
        } finally {
            Remove-Item Env:READER_KEYSTORE_FILE, Env:READER_KEYSTORE_PASSWORD, Env:READER_KEY_ALIAS, Env:READER_KEY_PASSWORD -ErrorAction SilentlyContinue
        }
    } finally { Pop-Location }

    $name = "tessellators-reader-$version.apk"
    $apk = "$dist\$name"
    Copy-Item "$source\app\build\outputs\apk\release\app-release.apk" $apk

    $build = Get-ChildItem "$env:ANDROID_HOME\build-tools" | Where-Object { $_.Name -match '^[\d.]+$' } |
        Sort-Object { [version]$_.Name } | Select-Object -Last 1
    Invoke-Tool "Certificate" { & "$($build.FullName)\apksigner.bat" verify --print-certs $apk | Set-Variable certs -Scope Script }
    $found = @($certs | Select-String 'certificate SHA-256 digest: ([0-9a-f]{64})' | ForEach-Object { $_.Matches[0].Groups[1].Value } | Sort-Object -Unique)
    if ($found.Count -ne 1 -or $found[0] -ne $certificate) { throw "Signed with another certificate: $found" }
    Write-Host $found[0]
    Invoke-Tool "App and version" { & "$($build.FullName)\aapt2.exe" dump badging $apk | Set-Variable badging -Scope Script }
    Write-Host $badging[0]
    if (-not $badging[0].StartsWith("package: name='$app' ") -or -not $badging[0].Contains(" versionName='$version' ")) { throw "Wrong app or version" }
    Push-Location $dist
    try { Invoke-Tool "Release APK stays under 50 MB" { & $bash "$($PSScriptRoot -replace '\\', '/')/check-size.sh" $name } } finally { Pop-Location }

    $sum = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLower()
    [IO.File]::WriteAllText("$dist\SHA256SUMS.txt", "$sum  $name`n", $utf8)
    Write-Host "$sum  $name"

    if ($DryRun) {
        Write-Host "Dry run: no release made"
    } elseif ($release) {
        Invoke-Tool "Update the draft $tag" { gh release upload $tag $apk "$dist\SHA256SUMS.txt" --clobber --repo $repo }
    } else {
        $flags = @("--draft", "--verify-tag")
        if ($version.Contains("-")) { $flags += "--prerelease" }
        Invoke-Tool "Draft $tag" {
            gh release create $tag $apk "$dist\SHA256SUMS.txt" @flags --title "Reader $version" --notes-file "$work\notes.md" --repo $repo
        }
    }
    Write-Host "Files: $dist"
} finally {
    Remove-Item -Recurse -Force $source -ErrorAction SilentlyContinue
    if (Test-Path $source) { Write-Warning "Could not delete $source" }
}
