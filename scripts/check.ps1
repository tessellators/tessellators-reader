# Everything that has to pass before a merge. Stops at the first failure.
#   .\scripts\check.ps1           build, unit tests, lint, APK size, known vulnerabilities
#   .\scripts\check.ps1 -Device   also the emulator tests, on the connected device or on the emulator -Avd
param([switch]$Device, [string]$Avd = "reader")
. "$PSScriptRoot\common.ps1"

function Test-OnDevice {
    $env:Path = "$env:ANDROID_HOME\platform-tools;$env:Path"
    $emulator = $null
    $chosen = $env:ANDROID_SERIAL
    if (-not $env:ANDROID_SERIAL) {
        # Emulators on other ports belong to other projects and are left alone.
        $own = "emulator-5580"
        $connected = @(adb devices | Select-String '^(\S+)\s+device$' | ForEach-Object { $_.Matches[0].Groups[1].Value } |
            Where-Object { $_ -eq $own -or $_ -notlike "emulator-*" })
        if ($connected.Count -gt 1) { throw "Several devices are connected. Choose one with ANDROID_SERIAL: $connected" }
        if ($connected.Count -eq 1) { $env:ANDROID_SERIAL = $connected[0] }
        else {
            $env:ANDROID_SERIAL = $own
            $emulator = Start-Process "$env:ANDROID_HOME\emulator\emulator.exe" -PassThru -WindowStyle Hidden `
                -ArgumentList "-avd", $Avd, "-port", "5580", "-no-window", "-no-audio", "-no-boot-anim", "-no-snapshot"
        }
    }
    try {
        if ($emulator) {
            $end = (Get-Date).AddMinutes(8)
            while ("$(adb shell getprop sys.boot_completed)".Trim() -ne "1") {
                if ($emulator.HasExited -or (Get-Date) -gt $end) { throw "The emulator $Avd did not start" }
                Start-Sleep 3
            }
            foreach ($scale in "window_animation_scale", "transition_animation_scale", "animator_duration_scale") {
                adb shell settings put global $scale 0
            }
        }
        Invoke-Tool "Emulator tests on $env:ANDROID_SERIAL" { & $bash scripts/instrumented.sh }
    } finally {
        if ($emulator) { adb emu kill | Out-Null }
        $env:ANDROID_SERIAL = $chosen
    }
}

Push-Location $root
try {
    Invoke-Tool "Build, unit tests, lint, R8 release build" {
        .\gradlew.bat assembleDebug testDebugUnitTest lintDebug assembleRelease
    }
    # Unsigned, unless this PC is set up to sign.
    $apk = Get-ChildItem app\build\outputs\apk\release\*.apk | Sort-Object LastWriteTime | Select-Object -Last 1
    Invoke-Tool "Release APK stays under 50 MB" { & $bash scripts/check-size.sh "app/build/outputs/apk/release/$($apk.Name)" }

    $report = Join-Path $root "build\dependencies.txt"
    New-Item -ItemType Directory -Force (Split-Path $report) | Out-Null
    Invoke-Tool "List the libraries" {
        # Not ">": Windows PowerShell would write UTF-16.
        $lines = .\gradlew.bat --console=plain :app:dependencies --configuration releaseRuntimeClasspath
        [IO.File]::WriteAllLines($report, [string[]]$lines)
    }
    Invoke-Tool "Look up known vulnerabilities" { python scripts\dependency_scan.py $report }

    if ($Device) { Test-OnDevice }
    Write-Host "All checks passed"
} finally { Pop-Location }
