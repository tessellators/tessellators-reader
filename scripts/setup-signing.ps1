# Creates the Tessellators Reader release keystore on THIS PC and stores it as GitHub Actions secrets.
# Run once, from the repository root, in PowerShell:  .\scripts\setup-signing.ps1
# Needs: gh CLI (signed in) and keytool (ships with Android Studio, under jbr\bin).
# BACK UP signing\tessellators-reader-release.jks and signing\password.txt (e.g. password manager).
# Losing them means future versions cannot update an installed Tessellators Reader.

$ErrorActionPreference = "Stop"
$repo = "tessellators/tessellators-reader"
$dir = Join-Path $PSScriptRoot "..\signing"
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$jks = Join-Path $dir "tessellators-reader-release.jks"
$pwFile = Join-Path $dir "password.txt"

$keytool = (Get-Command keytool -ErrorAction SilentlyContinue).Source
if (-not $keytool) { $keytool = "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" }
if (-not (Test-Path $keytool)) { throw "keytool not found. Install Android Studio or a JDK, or add keytool to PATH." }

if (Test-Path $jks) { throw "$jks already exists. Refusing to overwrite a signing key." }

$bytes = New-Object byte[] 24
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)  # works in Windows PowerShell 5.1
$pw = [Convert]::ToBase64String($bytes).Replace("+", "A").Replace("/", "B").TrimEnd("=")
Set-Content -Path $pwFile -Value $pw -NoNewline

& $keytool -genkeypair -keystore $jks -storetype PKCS12 -alias reader -keyalg RSA -keysize 4096 `
    -validity 36500 -storepass $pw -keypass $pw -dname "CN=Tessellators Reader"
if ($LASTEXITCODE -ne 0) { throw "keytool failed" }

[Convert]::ToBase64String([IO.File]::ReadAllBytes($jks)) | gh secret set READER_KEYSTORE_BASE64 --repo $repo
$pw | gh secret set READER_KEYSTORE_PASSWORD --repo $repo
$pw | gh secret set READER_KEY_PASSWORD --repo $repo
"reader" | gh secret set READER_KEY_ALIAS --repo $repo

Write-Host ""
Write-Host "Done. Secrets set on $repo. Now back up the 'signing' folder somewhere safe."
gh secret list --repo $repo
