# Shared helpers for the Alarma adb scripts. Dot-source it: . "$PSScriptRoot\common.ps1"
$ErrorActionPreference = "Stop"

$script:Adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $script:Adb) {
    $candidate = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
    if (Test-Path $candidate) { $script:Adb = $candidate }
}
if (-not $script:Adb) {
    throw "adb not found. Install Android SDK Platform-Tools and add them to PATH."
}

$script:CompanionPackage = "app.alarma.sync"
$script:ClockPackage = "com.sec.android.app.clockpackage"
$script:GadgetbridgePackages = @(
    "nodomain.freeyourgadget.gadgetbridge.alarma",
    "nodomain.freeyourgadget.gadgetbridge",
    "nodomain.freeyourgadget.gadgetbridge.nightly",
    "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble")

function Invoke-Native {
    # Runs a program and returns its standard output as text; standard error goes to
    # $script:LastNativeError. Windows PowerShell 5.1 turns redirected stderr lines (adb prints
    # "* daemon not running; starting now" there) into errors, which "Stop" would make fatal,
    # so the preference is relaxed for this call only.
    $ErrorActionPreference = "Continue"
    $out = New-Object System.Collections.Generic.List[string]
    $err = New-Object System.Collections.Generic.List[string]
    & $args[0] @($args | Select-Object -Skip 1) 2>&1 | ForEach-Object {
        if ($_ -is [System.Management.Automation.ErrorRecord]) { $err.Add($_.Exception.Message) } else { $out.Add("$_") }
    }
    $script:LastNativeError = $err -join "`n"
    return $out -join "`n"
}

function Invoke-Adb {
    # Runs adb and returns its standard output; throws if adb fails.
    $output = Invoke-Native $script:Adb @args
    if ($LASTEXITCODE -ne 0) { throw "adb $args failed:`n$output`n$script:LastNativeError" }
    return $output.TrimEnd()
}

function Invoke-AdbShell([string]$Command) {
    return Invoke-Adb shell $Command
}

function Assert-Device {
    $state = (Invoke-Native $script:Adb get-state).Trim()
    if ($state -ne "device") {
        throw "No phone connected (adb get-state: $state $script:LastNativeError). Enable USB debugging and accept the prompt on the phone."
    }
}

function Get-GadgetbridgePackage {
    $installed = Invoke-AdbShell "pm list packages nodomain.freeyourgadget.gadgetbridge"
    foreach ($pkg in $script:GadgetbridgePackages) {
        if ($installed -match "package:$([regex]::Escape($pkg))(\r?\n|$)") { return $pkg }
    }
    return $null
}

function Assert-Mac([string]$Mac) {
    if ($Mac -notmatch '^([0-9A-F]{2}:){5}[0-9A-F]{2}$') {
        throw "Band MAC must look like AA:BB:CC:DD:EE:FF (upper case)."
    }
}
