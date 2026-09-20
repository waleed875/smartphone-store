param(
    [string]$Version = '1.2.1',
    [string]$OutputDir = (Join-Path (Get-Location) 'client-release')
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$frontend = Join-Path $root 'frontend'
$backend = Join-Path $root 'backend'
$desktop = Join-Path $root 'desktop'
$buildTools = Join-Path $root 'build-tools-client'
$bundle = Join-Path $root 'release-bundle-client'
$zip = Join-Path $OutputDir "SmartphoneStore-$Version-Windows-x64.zip"
$installerName = "SmartphoneStore-Desktop-$Version-Setup.exe"

New-Item -ItemType Directory -Force -Path $OutputDir,$buildTools | Out-Null

Write-Host '1/5 Building frontend...'
Push-Location $frontend
try {
    if (Test-Path 'package-lock.json') { npm ci --no-audit --no-fund }
    else { npm install --no-audit --no-fund }
    if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
    npm run build
    if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed.' }
} finally { Pop-Location }

Write-Host '2/5 Verifying and packaging backend...'
Push-Location $backend
try {
    mvn -B -ntp verify
    if ($LASTEXITCODE -ne 0) { throw 'Maven verification failed.' }
} finally { Pop-Location }

$jar = Join-Path $backend "target\smartphone-store-backend-$Version.jar"
if (-not (Test-Path $jar)) { throw "Expected backend JAR was not produced: $jar" }

Write-Host '3/5 Building Electron installer...'
Push-Location $desktop
try {
    npm install --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw 'Desktop dependency installation failed.' }
    $env:CSC_IDENTITY_AUTO_DISCOVERY = 'false'
    npm run dist:win
    if ($LASTEXITCODE -ne 0) { throw 'Desktop installer build failed.' }
} finally {
    Remove-Item Env:CSC_IDENTITY_AUTO_DISCOVERY -ErrorAction SilentlyContinue
    Pop-Location
}

$installer = Join-Path $desktop "dist\$installerName"
if (-not (Test-Path $installer)) { throw "Expected desktop installer was not produced: $installer" }

Write-Host '4/5 Preparing WinSW and release bundle...'
$winsw = Join-Path $buildTools 'WinSW-x64.exe'
if (-not (Test-Path $winsw)) {
    Invoke-WebRequest -Uri 'https://github.com/winsw/winsw/releases/download/v2.12.0/WinSW-x64.exe' -OutFile $winsw
}
if ((Get-Item $winsw).Length -ne 18243033) { throw 'Unexpected WinSW v2.12.0 binary size.' }

& (Join-Path $PSScriptRoot 'New-ReleaseBundle.ps1') -JarPath $jar -DesktopInstaller $installer -WinSwPath $winsw -Version $Version -Signed $false -OutputDir $bundle
if ($LASTEXITCODE -and $LASTEXITCODE -ne 0) { throw 'Release bundle assembly failed.' }

Write-Host '5/5 Creating client ZIP and release checksums...'
if (Test-Path $zip) { Remove-Item $zip -Force }
Compress-Archive -Path (Join-Path $bundle '*') -DestinationPath $zip -CompressionLevel Optimal

$releaseHashes = Join-Path $OutputDir 'SHA256SUMS-release.txt'
@($zip,$installer) | ForEach-Object {
    $hash=(Get-FileHash $_ -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $(Split-Path $_ -Leaf)"
} | Set-Content -Encoding ascii $releaseHashes

Write-Host ''
Write-Host 'CLIENT RELEASE READY'
Write-Host "ZIP: $zip"
Write-Host "Installer: $installer"
Write-Host "Checksums: $releaseHashes"
Write-Host 'Take the ZIP to the client PC. Extract it and follow docs\CLIENT_INSTALL_TODAY.md.'
