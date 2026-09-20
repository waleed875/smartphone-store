param(
    [string]$BundleDir = (Split-Path $PSScriptRoot -Parent),
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore')
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator

$jar = Join-Path $BundleDir 'server\app.jar'
$winsw = Join-Path $BundleDir 'tools\WinSW-x64.exe'
$desktop = Get-ChildItem (Join-Path $BundleDir 'desktop') -Filter '*-Setup.exe' -File | Select-Object -First 1
if (-not (Test-Path $jar)) { throw "Backend JAR is missing: $jar" }
if (-not (Test-Path $winsw)) { throw "WinSW is missing: $winsw" }
if (-not $desktop) { throw 'Desktop installer is missing from the release bundle.' }
if (Get-Service -Name 'SmartphoneStoreBackend' -ErrorAction SilentlyContinue) {
    throw 'SmartphoneStoreBackend is already installed. Use Update-Release.ps1 instead of a fresh install.'
}

Write-Host 'Step 1/4: initialize the local application and database connection.'
& (Join-Path $PSScriptRoot 'Initialize-Production.ps1') -JarPath $jar -InstallDir $InstallDir
if ($LASTEXITCODE -and $LASTEXITCODE -ne 0) { throw 'Production initialization failed.' }

Write-Host 'Step 2/4: install and start the Windows backend service.'
& (Join-Path $PSScriptRoot 'Install-Service.ps1') -WinSwPath $winsw -InstallDir $InstallDir
if ($LASTEXITCODE -and $LASTEXITCODE -ne 0) { throw 'Windows service installation failed.' }

Write-Host 'Step 3/4: install daily backup task and create the first verified backup.'
& (Join-Path $PSScriptRoot 'Install-BackupTask.ps1') -InstallDir $InstallDir
if ($LASTEXITCODE -and $LASTEXITCODE -ne 0) { throw 'Daily backup task installation failed.' }
& (Join-Path $PSScriptRoot 'Backup-Database.ps1') -InstallDir $InstallDir
if ($LASTEXITCODE -and $LASTEXITCODE -ne 0) { throw 'Initial database backup failed.' }

Write-Host 'Step 4/4: verify production readiness before starting the desktop installer.'
& (Join-Path $PSScriptRoot 'Test-ProductionReadiness.ps1') -InstallDir $InstallDir
if ($LASTEXITCODE -and $LASTEXITCODE -ne 0) { throw 'Production readiness check failed.' }

Write-Host "Starting desktop installer: $($desktop.Name)"
Start-Process -FilePath $desktop.FullName -Wait
Write-Host 'Fresh installation workflow completed. Open Smartphone Store from the desktop shortcut and complete the first-run store setup.'
