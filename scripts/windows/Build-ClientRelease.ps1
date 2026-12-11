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
$compose = Join-Path $root 'compose.dev.yml'
$buildTools = Join-Path $root 'build-tools-client'
$bundle = Join-Path $root 'release-bundle-client'
$zip = Join-Path $OutputDir "SmartphoneStore-$Version-Windows-x64.zip"
$installerName = "SmartphoneStore-Desktop-$Version-Setup.exe"
$testDb = 'smartphone_store_release_test'

New-Item -ItemType Directory -Force -Path $OutputDir,$buildTools | Out-Null

try {
    $nodeText = (& node --version 2>$null).TrimStart('v')
    $nodeVersion = [version]$nodeText
} catch {
    throw 'Node.js was not found. Install Node.js 24 before building the client release.'
}
if ($nodeVersion -lt [version]'22.12.0') {
    throw "Node.js 22.12.0 or newer is required by Electron 44. Found $nodeVersion. Install Node.js 24, reopen PowerShell, then run this script again."
}

Write-Host "Node.js $nodeVersion detected."

Write-Host '1/5 Building frontend...'
Push-Location $frontend
try {
    $trackedFrontendLock = (& git -C $root ls-files -- 'frontend/package-lock.json')
    if (-not [string]::IsNullOrWhiteSpace(($trackedFrontendLock -join ''))) {
        Write-Host 'Using tracked frontend package-lock.json with npm ci.'
        npm ci --no-audit --no-fund
    } else {
        Write-Host 'No tracked frontend package-lock.json found; using npm install and ignoring any stale local lock state.'
        npm install --no-audit --no-fund
    }
    if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
    npm run build
    if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed.' }
} finally { Pop-Location }

Write-Host '2/5 Running backend verification with PostgreSQL integration tests...'
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw 'Docker is required for the release verification database. Install/start Docker Desktop and run this script again.'
}
& docker compose -f $compose up -d postgres
if ($LASTEXITCODE -ne 0) { throw 'Could not start PostgreSQL 18 test container.' }

$ready = $false
for ($i=0; $i -lt 30; $i++) {
    & docker compose -f $compose exec -T postgres pg_isready -U smartphone_store -d smartphone_store *> $null
    if ($LASTEXITCODE -eq 0) { $ready=$true; break }
    Start-Sleep -Seconds 2
}
if (-not $ready) { throw 'PostgreSQL 18 test container did not become ready.' }

& docker compose -f $compose exec -T postgres psql -U smartphone_store -d postgres -v ON_ERROR_STOP=1 -c "DROP DATABASE IF EXISTS $testDb WITH (FORCE);"
if ($LASTEXITCODE -ne 0) { throw 'Could not reset the release test database.' }
& docker compose -f $compose exec -T postgres psql -U smartphone_store -d postgres -v ON_ERROR_STOP=1 -c "CREATE DATABASE $testDb OWNER smartphone_store;"
if ($LASTEXITCODE -ne 0) { throw 'Could not create the release test database.' }

$env:TEST_DB_URL = "jdbc:postgresql://127.0.0.1:5432/$testDb"
$env:TEST_DB_USERNAME = 'smartphone_store'
$env:TEST_DB_PASSWORD = 'smartphone_store'
Push-Location $backend
try {
    mvn -B -ntp clean verify
    if ($LASTEXITCODE -ne 0) { throw 'Maven verification or PostgreSQL integration tests failed.' }
} finally {
    Pop-Location
    Remove-Item Env:TEST_DB_URL,Env:TEST_DB_USERNAME,Env:TEST_DB_PASSWORD -ErrorAction SilentlyContinue
    & docker compose -f $compose exec -T postgres psql -U smartphone_store -d postgres -v ON_ERROR_STOP=1 -c "DROP DATABASE IF EXISTS $testDb WITH (FORCE);" *> $null
}

$jar = Join-Path $backend "target\smartphone-store-backend-$Version.jar"
if (-not (Test-Path $jar)) { throw "Expected backend JAR was not produced: $jar" }

Write-Host '3/5 Building Electron installer...'
Push-Location $desktop
try {
    npm install --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw 'Desktop dependency installation failed.' }
    $env:CSC_IDENTITY_AUTO_DISCOVERY = 'false'

    $desktopBuilt = $false
    for ($attempt=1; $attempt -le 3; $attempt++) {
        Write-Host "Electron build attempt $attempt/3..."
        npm run dist:win
        if ($LASTEXITCODE -eq 0) { $desktopBuilt=$true; break }
        if ($attempt -lt 3) {
            Write-Warning 'Electron download/build failed. Retrying after a short pause; transient ECONNRESET errors are safe to retry.'
            Start-Sleep -Seconds (5 * $attempt)
        }
    }
    if (-not $desktopBuilt) { throw 'Desktop installer build failed after 3 attempts.' }
} finally {
    Remove-Item Env:CSC_IDENTITY_AUTO_DISCOVERY -ErrorAction SilentlyContinue
    Pop-Location
}

$installer = Join-Path $desktop "dist\$installerName"
if (-not (Test-Path $installer)) { throw "Expected desktop installer was not produced: $installer" }

Write-Host '4/5 Preparing WinSW and release bundle...'
$winsw = Join-Path $buildTools 'WinSW-x64.exe'
if (-not (Test-Path $winsw)) {
    $downloaded=$false
    for ($attempt=1; $attempt -le 3; $attempt++) {
        try {
            Invoke-WebRequest -Uri 'https://github.com/winsw/winsw/releases/download/v2.12.0/WinSW-x64.exe' -OutFile $winsw
            $downloaded=$true
            break
        } catch {
            if (Test-Path $winsw) { Remove-Item $winsw -Force }
            if ($attempt -eq 3) { throw }
            Start-Sleep -Seconds (5 * $attempt)
        }
    }
    if (-not $downloaded) { throw 'WinSW download failed.' }
}
if ((Get-Item $winsw).Length -ne 18243033) { throw 'Unexpected WinSW v2.12.0 binary size.' }

$runtime = Join-Path $buildTools 'java-runtime'
& (Join-Path $PSScriptRoot 'Build-JavaRuntime.ps1') -OutputDir $runtime
& (Join-Path $PSScriptRoot 'New-ReleaseBundle.ps1') -JarPath $jar -DesktopInstaller $installer -WinSwPath $winsw -RuntimeDir $runtime -Version $Version -Signed $false -OutputDir $bundle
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
