# Shared by check.ps1 and release.ps1. Works in Windows PowerShell 5.1 and newer.
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent

# Where the tools are: an environment variable wins, then local.properties, which git ignores.
$local = @{}
$file = Join-Path $root "local.properties"
if (Test-Path $file) {
    foreach ($line in Get-Content $file) {
        if ($line -match '^\s*([\w.]+)\s*=\s*(.+?)\s*$') { $local[$Matches[1]] = $Matches[2] -replace '\\(.)', '$1' }
    }
}
$tools = [ordered]@{ JAVA_HOME = "jdk.dir"; ANDROID_HOME = "sdk.dir"; ANDROID_AVD_HOME = "avd.dir" }
foreach ($name in $tools.Keys) {
    if (-not [Environment]::GetEnvironmentVariable($name) -and $local[$tools[$name]]) {
        [Environment]::SetEnvironmentVariable($name, $local[$tools[$name]])
    }
}
foreach ($name in "JAVA_HOME", "ANDROID_HOME") {
    $path = [Environment]::GetEnvironmentVariable($name)
    if (-not $path -or -not (Test-Path $path)) { throw "Set $name, or $($tools[$name]) in local.properties" }
}

# The bash of Git for Windows. A plain "bash" may be the one of WSL, which has none of these tools.
$bash = Join-Path (git --exec-path) "..\..\..\bin\bash.exe"
if (-not (Test-Path $bash)) { throw "Git Bash not found" }

# Runs a program and stops the script when it fails, which PowerShell does not do by itself.
function Invoke-Tool([string]$What, [scriptblock]$Command) {
    Write-Host "== $What"
    $global:LASTEXITCODE = 0
    & $Command
    if ($LASTEXITCODE -ne 0) { throw "$What failed with code $LASTEXITCODE" }
}
