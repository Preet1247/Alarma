<#
  Builds "Gadgetbridge (Alarma)" on Windows: upstream Gadgetbridge at the pinned commit plus the
  patches in .\patches. The upstream source is fetched fresh; nothing upstream is modified here.

  Usage:  powershell -ExecutionPolicy Bypass -File build.ps1 [-WorkDir C:\src\gb-alarma]
  Needs:  Git for Windows, JDK 21 (Android Studio's bundled JBR works), Android SDK.
  Optional signing (else your local debug key is used):
          $env:ALARMA_STORE_FILE, $env:ALARMA_STORE_PASSWORD, $env:ALARMA_KEY_ALIAS, $env:ALARMA_KEY_PASSWORD
#>
param(
    [string]$WorkDir = (Join-Path $PSScriptRoot "build\Gadgetbridge"),
    [string]$UpstreamUrl = "https://codeberg.org/Freeyourgadget/Gadgetbridge.git"
)
$ErrorActionPreference = "Stop"

function Invoke-Git { & git @args; if ($LASTEXITCODE -ne 0) { throw "git $args failed" } }

$commit = (Get-Content (Join-Path $PSScriptRoot "UPSTREAM_COMMIT") -Raw).Trim()
$out = Join-Path $PSScriptRoot "build\apk"
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
if (-not (Test-Path $sdk)) { throw "Android SDK not found; set ANDROID_HOME" }
if (-not $env:JAVA_HOME -and (Test-Path "C:\Program Files\Android\Android Studio\jbr")) {
    $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
}

if (-not (Test-Path (Join-Path $WorkDir ".git"))) {
    New-Item -ItemType Directory -Force $WorkDir | Out-Null
    Invoke-Git init -q $WorkDir
    Invoke-Git -C $WorkDir remote add origin $UpstreamUrl
}

Write-Host "== Fetching upstream $commit"
Invoke-Git -C $WorkDir fetch -q --depth 1 origin $commit
if (Test-Path (Join-Path $WorkDir ".git\rebase-apply")) { Invoke-Git -C $WorkDir am --abort }
Invoke-Git -C $WorkDir checkout -q --force --detach $commit
Invoke-Git -C $WorkDir clean -q -fd

Write-Host "== Applying patches"
$patches = Get-ChildItem (Join-Path $PSScriptRoot "patches\*.patch") | Sort-Object Name | ForEach-Object { $_.FullName }
Invoke-Git -C $WorkDir -c user.name="Alarma build" -c user.email="alarma@localhost" -c core.autocrlf=false am -q --3way @patches

"sdk.dir=$($sdk -replace '\\', '/')" | Set-Content -Encoding ASCII (Join-Path $WorkDir "local.properties")

$gradleArgs = @("--no-daemon", ":app:assembleMainlineAlarma")
if ($env:ALARMA_STORE_FILE) {
    $gradleArgs = @(
        "-Dalarma_store_file=$env:ALARMA_STORE_FILE",
        "-Dalarma_store_password=$env:ALARMA_STORE_PASSWORD",
        "-Dalarma_key_alias=$env:ALARMA_KEY_ALIAS",
        "-Dalarma_key_password=$env:ALARMA_KEY_PASSWORD") + $gradleArgs
}

Write-Host "== Building (this takes a while)"
Push-Location $WorkDir
try {
    & .\gradlew.bat @gradleArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
} finally { Pop-Location }

New-Item -ItemType Directory -Force $out | Out-Null
Copy-Item (Join-Path $WorkDir "app\build\outputs\apk\mainline\alarma\*.apk") $out
Write-Host "== Done:"
Get-ChildItem $out
