param(
    [string]$InstallDir = $(if ($env:ProgramData) { Join-Path $env:ProgramData 'SmartphoneStore' } else { Join-Path $HOME '.smartphone-store' }),
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 5432,
    [string]$DbName = 'smartphone_store',
    [string]$DbUser = 'smartphone_store',
    [int]$RetentionDays = 30,
    [string]$PgDumpPath = ''
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-LocalDatabaseHost $DbHost

$pgDump = if ([string]::IsNullOrWhiteSpace($PgDumpPath)) { Find-PostgresTool 'pg_dump' } else { (Resolve-Path $PgDumpPath).Path }
$password = Read-DbPassword $InstallDir

if (-not $PSBoundParameters.ContainsKey('RetentionDays')) {
    try {
        $psql = Find-PostgresTool 'psql'
        $env:PGPASSWORD = $password
        $configured = (& $psql -h $DbHost -p $DbPort -U $DbUser -d $DbName -tA -c 'SELECT backup_retention_days FROM store_settings WHERE id=1;' 2>$null | Out-String).Trim()
        if ($LASTEXITCODE -eq 0 -and $configured -match '^\d+$') {
            $RetentionDays = [int]$configured
            Write-Host "Backup retention loaded from store settings: $RetentionDays day(s)"
        }
    } catch {
        Write-Warning 'Could not read backup retention from store settings; using the script default.'
    } finally {
        Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    }
}
if ($RetentionDays -lt 1 -or $RetentionDays -gt 3650) { throw 'RetentionDays must be between 1 and 3650.' }

$backupDir = Join-Path $InstallDir 'backups'
New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$file = Join-Path $backupDir ("smartphone-store-$stamp.dump")
try {
    $env:PGPASSWORD = $password
    & $pgDump -h $DbHost -p $DbPort -U $DbUser -d $DbName -F c --no-owner --no-privileges -f $file
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $file)) { throw 'pg_dump failed.' }
} finally {
    Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    $password = $null
}

$hash = (Get-FileHash -Algorithm SHA256 -Path $file).Hash.ToLowerInvariant()
[IO.File]::WriteAllText("$file.sha256","$hash  $([IO.Path]::GetFileName($file))`n",(New-Object Text.UTF8Encoding($false)))
Get-ChildItem $backupDir -Filter 'smartphone-store-*.dump*' -File | Where-Object { $_.LastWriteTime -lt (Get-Date).AddDays(-$RetentionDays) } | Remove-Item -Force
Write-Host "Backup created: $file"
Write-Host "SHA256: $hash"
