param(
    [Parameter(Mandatory=$true)][string]$BackupPath,
    [string]$InstallDir = $(if ($env:ProgramData) { Join-Path $env:ProgramData 'SmartphoneStore' } else { Join-Path $HOME '.smartphone-store' }),
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 5432,
    [string]$DbName = 'smartphone_store',
    [string]$DbUser = 'smartphone_store',
    [string]$ServiceId = 'SmartphoneStoreBackend',
    [switch]$SkipPreRestoreBackup,
    [switch]$ConfirmRestore,
    [switch]$SkipServiceControl,
    [string]$PgRestorePath = ''
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-LocalDatabaseHost $DbHost
if (-not $SkipServiceControl) {
    if (-not (Test-IsWindows)) { throw 'Service control is only supported on Windows. Use -SkipServiceControl only for controlled automation.' }
    Assert-Administrator
}
$backup = (Resolve-Path $BackupPath).Path
$pgRestore = if ([string]::IsNullOrWhiteSpace($PgRestorePath)) { Find-PostgresTool 'pg_restore' } else { (Resolve-Path $PgRestorePath).Path }

$hashFile = "$backup.sha256"
if (Test-Path $hashFile) {
    $expected = ((Get-Content $hashFile -Raw).Trim() -split '\s+')[0].ToLowerInvariant()
    $actual = (Get-FileHash -Algorithm SHA256 -Path $backup).Hash.ToLowerInvariant()
    if ($expected -ne $actual) { throw 'Backup checksum does not match. Restore aborted.' }
}

if (-not $ConfirmRestore) {
    $confirmation = Read-Host "Type RESTORE to replace database '$DbName' from $backup"
    if ($confirmation -cne 'RESTORE') { throw 'Restore cancelled.' }
}

if (-not $SkipPreRestoreBackup) {
    & (Join-Path $PSScriptRoot 'Backup-Database.ps1') -InstallDir $InstallDir -DbHost $DbHost -DbPort $DbPort -DbName $DbName -DbUser $DbUser -RetentionDays 30
}

$service = $null
$wasRunning = $false
if (-not $SkipServiceControl) {
    $service = Get-Service -Name $ServiceId -ErrorAction SilentlyContinue
    $wasRunning = $service -and $service.Status -eq 'Running'
    if ($wasRunning) {
        Stop-Service -Name $ServiceId -Force
        (Get-Service -Name $ServiceId).WaitForStatus('Stopped',[TimeSpan]::FromSeconds(30))
    }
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

if ($success -and $wasRunning -and -not $SkipServiceControl) {
    Start-Service -Name $ServiceId
    (Get-Service -Name $ServiceId).WaitForStatus('Running',[TimeSpan]::FromSeconds(30))
}
Write-Host "Restore completed from $backup"
