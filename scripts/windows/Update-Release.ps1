param(
    [string]$BundleDir = (Split-Path $PSScriptRoot -Parent),
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore'),
    [string]$ServiceId = 'SmartphoneStoreBackend'
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator

$newJar = Join-Path $BundleDir 'server\app.jar'
$appJar = Join-Path $InstallDir 'app.jar'
if (-not (Test-Path $newJar)) { throw "Release backend JAR is missing: $newJar" }
if (-not (Test-Path $appJar)) { throw "Installed backend JAR is missing: $appJar" }
$service = Get-Service -Name $ServiceId -ErrorAction Stop
if ($service.Status -ne 'Running') { throw "Service $ServiceId must be running before a managed update." }

Write-Host 'Creating a database backup before the update.'
& (Join-Path $PSScriptRoot 'Backup-Database.ps1') -InstallDir $InstallDir
if ($LASTEXITCODE -and $LASTEXITCODE -ne 0) { throw 'Backup failed; update aborted.' }

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$rollbackJar = Join-Path $InstallDir ("app.jar.pre-update-$stamp")
Copy-Item $appJar $rollbackJar -Force

try {
    Stop-Service -Name $ServiceId -Force
    (Get-Service -Name $ServiceId).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(30))
    Copy-Item $newJar $appJar -Force
    Start-Service -Name $ServiceId
    (Get-Service -Name $ServiceId).WaitForStatus('Running',[TimeSpan]::FromSeconds(30))
    $healthy = $false
    for ($i=0; $i -lt 60; $i++) {
        try {
            $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/actuator/health' -TimeoutSec 2
            if ($health.status -eq 'UP') { $healthy=$true; break }
        } catch { }
        Start-Sleep -Seconds 1
    }
    if (-not $healthy) { throw 'Updated backend did not become healthy.' }
    Write-Host 'Backend update completed and Flyway migrations started successfully.'
} catch {
    Write-Warning "Update failed: $($_.Exception.Message). Rolling back the previous application JAR."
    Stop-Service -Name $ServiceId -Force -ErrorAction SilentlyContinue
    Copy-Item $rollbackJar $appJar -Force
    Start-Service -Name $ServiceId
    throw
}

$desktop = Get-ChildItem (Join-Path $BundleDir 'desktop') -Filter '*-Setup.exe' -File | Select-Object -First 1
if ($desktop) {
    Write-Host 'Starting the desktop installer/upgrader.'
    Start-Process -FilePath $desktop.FullName -Wait
}
