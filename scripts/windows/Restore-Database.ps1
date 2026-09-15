param(
    [Parameter(Mandatory=$true)][string]$BackupPath,
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore'),
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 5432,
    [string]$DbName = 'smartphone_store',
    [string]$DbUser = 'smartphone_store',
    [string]$ServiceId = 'SmartphoneStoreBackend',
    [switch]$SkipPreRestoreBackup
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator
Assert-LocalDatabaseHost $DbHost
$backup = (Resolve-Path $BackupPath).Path
$pgRestore = Find-PostgresTool 'pg_restore'

$hashFile = "$backup.sha256"
if (Test-Path $hashFile) {
    $expected = ((Get-Content $hashFile -Raw).Trim() -split '\s+')[0].ToLowerInvariant()
    $actual = (Get-FileHash -Algorithm SHA256 -Path $backup).Hash.ToLowerInvariant()
    if ($expected -ne $actual) { throw 'Backup checksum does not match. Restore aborted.' }
}

$confirmation = Read-Host "Type RESTORE to replace database '$DbName' from $backup"
if ($confirmation -cne 'RESTORE') { throw 'Restore cancelled.' }

if (-not $SkipPreRestoreBackup) {
    & (Join-Path $PSScriptRoot 'Backup-Database.ps1') -InstallDir $InstallDir -DbHost $DbHost -DbPort $DbPort -DbName $DbName -DbUser $DbUser -RetentionDays 30
    if ($LASTEXITCODE -ne 0) { throw 'Pre-restore backup failed. Restore aborted.' }
}

$service = Get-Service -Name $ServiceId -ErrorAction SilentlyContinue
$wasRunning = $service -and $service.Status -eq 'Running'
if ($wasRunning) {
    Stop-Service -Name $ServiceId -Force
    (Get-Service -Name $ServiceId).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(30))
}

$password = Read-DbPassword $InstallDir
$success = $false
try {
    $env:PGPASSWORD = $password
    & $pgRestore -h $DbHost -p $DbPort -U $DbUser -d $DbName --clean --if-exists --no-owner --no-privileges --exit-on-error --single-transaction $backup
    if ($LASTEXITCODE -ne 0) { throw 'pg_restore failed. The backend service remains stopped for inspection.' }
    $success = $true
} finally {
    Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    $password = $null
}

if ($success -and $wasRunning) {
    Start-Service -Name $ServiceId
    (Get-Service -Name $ServiceId).WaitForStatus('Running',[TimeSpan]::FromSeconds(30))
}
Write-Host "Restore completed from $backup"
