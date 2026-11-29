# One-entry-point setup for a NEW local Windows installation.
# PostgreSQL and Java are verified before modifying the local database.
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator
if (-not (Test-IsWindows)) { throw 'Local installer requires Windows 10/11.' }
if (Get-Service -Name 'SmartphoneStoreBackend' -ErrorAction SilentlyContinue) {
    throw 'The application is already installed. Use Update-Release.ps1 instead.'
}
$bundle = Split-Path $PSScriptRoot -Parent
$jar = Join-Path $bundle 'server\app.jar'
$winsw = Join-Path $bundle 'tools\WinSW-x64.exe'
$installers = @(Get-ChildItem (Join-Path $bundle 'desktop') -Filter '*-Setup.exe' -File -ErrorAction SilentlyContinue)
if (-not (Test-Path $jar) -or -not (Test-Path $winsw) -or $installers.Count -ne 1) {
    throw 'Extract the COMPLETE release ZIP before installing. Server, WinSW and Desktop installer must exist.'
}
$java = Get-Command java -ErrorAction SilentlyContinue
if (-not $java) { throw 'Java 21 is missing. Install Java 21, then run this installer again.' }
$version = (& $java.Source --version | Select-Object -First 1) -join ''
if ($version -notmatch '^(?:openjdk|java)\s+21(?:\.|\s|$)') {
    throw "Java 21 is required. Installed: $version"
}
$null = Find-PostgresTool 'psql'
$null = Find-PostgresTool 'pg_dump'
$null = Find-PostgresTool 'pg_restore'
Write-Host 'Preparing the LOCAL database (no cloud server is used).'
& (Join-Path $PSScriptRoot 'Prepare-ClientDatabase.ps1')
Write-Host 'Installing local service, backup schedule and desktop shortcut.'
& (Join-Path $PSScriptRoot 'Install-Release.ps1')
Write-Host 'Installation complete: launch Smartphone Store from the desktop shortcut.'
