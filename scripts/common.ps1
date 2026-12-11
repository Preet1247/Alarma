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

function Invoke-Adb {
    # Runs adb and returns its output as text; throws if adb fails.
    $output = & $script:Adb @args 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { throw "adb $args failed:`n$output" }
    return $output.TrimEnd()
}

function Invoke-AdbShell([string]$Command) {
    return Invoke-Adb shell $Command
}

function Assert-Device {
    $state = (& $script:Adb get-state 2>&1 | Out-String).Trim()
    if ($state -ne "device") {
        throw "No phone connected (adb get-state: $state). Enable USB debugging and accept the prompt on the phone."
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
