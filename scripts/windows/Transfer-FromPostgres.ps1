# Export a Smartphone Store PostgreSQL database from a remote machine.
# Default behavior is backup-only. Restoring locally requires -Import and two confirmations.
param(
    [Parameter(Mandatory=$true)][ValidateNotNullOrEmpty()][string]$SourceHost,
    [ValidateRange(1,65535)][int]$SourcePort = 5432,
    [ValidatePattern('^[A-Za-z_][A-Za-z0-9_]*$')][string]$SourceDbName = 'smartphone_store',
    [ValidatePattern('^[A-Za-z_][A-Za-z0-9_]*$')][string]$SourceDbUser = 'smartphone_store',
    [ValidateSet('verify-full','verify-ca','require')][string]$SslMode = 'verify-full',
    [string]$SslRootCert = '',
    [string]$BackupDir = (Join-Path $HOME 'SmartphoneStore-Migration'),
    [switch]$Import,
    [string]$InstallDir = $(if ($env:ProgramData) { Join-Path $env:ProgramData 'SmartphoneStore' } else { Join-Path $HOME '.smartphone-store' }),
    [string]$DbHost = '127.0.0.1',
    [ValidateRange(1,65535)][int]$DbPort = 5432,
    [ValidatePattern('^[A-Za-z_][A-Za-z0-9_]*$')][string]$DbName = 'smartphone_store',
    [ValidatePattern('^[A-Za-z_][A-Za-z0-9_]*$')][string]$DbUser = 'smartphone_store'
)

. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-LocalDatabaseHost $DbHost
if ([string]::IsNullOrWhiteSpace($SourceHost) -or $SourceHost -match '[\s/\\@:]') {
    throw 'SourceHost must be a hostname or IPv4 address, without a URL, port or credentials.'
}
if ($SourceHost -in @('127.0.0.1','localhost','::1') -and $SourcePort -eq $DbPort -and $SourceDbName -eq $DbName) {
    throw 'Source and destination resolve to the same local database. Refusing self-import.'
}
if ($SslMode -eq 'require') {
    Write-Warning 'SSL require encrypts traffic but does NOT verify the server identity. Prefer verify-full with a trusted CA.'
}
if ($SslRootCert -and -not (Test-Path -LiteralPath $SslRootCert -PathType Leaf)) {
    throw "TLS CA certificate not found: $SslRootCert"
}
$pgDump = Find-PostgresTool 'pg_dump'
$pgRestore = Find-PostgresTool 'pg_restore'
$psql = Find-PostgresTool 'psql'
New-Item -ItemType Directory -Force -Path $BackupDir | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$file = Join-Path $BackupDir "smartphone-store-transfer-$stamp.dump"
if (Test-Path -LiteralPath $file) { throw 'Backup name already exists. Try again later.' }

# Keep aggregate values as a snapshot for post-import verification. Stop source writes
# before migration; a separate psql query and pg_dump cannot share the same snapshot.
$fingerprintSql = @'
SELECT jsonb_build_object(
  'customers',(SELECT count(*) FROM customers),
  'suppliers',(SELECT count(*) FROM suppliers),
  'sales',(SELECT count(*) FROM sales),
  'sales_total',(SELECT coalesce(sum(total),0) FROM sales),
  'sale_returns',(SELECT count(*) FROM sale_returns),
  'sale_returns_total',(SELECT coalesce(sum(total),0) FROM sale_returns),
  'expenses',(SELECT count(*) FROM expenses),
  'expenses_total',(SELECT coalesce(sum(amount),0) FROM expenses),
  'stock_rows',(SELECT count(*) FROM stock_balances),
  'stock_quantity',(SELECT coalesce(sum(quantity),0) FROM stock_balances),
  'stock_cost',(SELECT coalesce(sum(total_cost),0) FROM stock_balances),
  'serial_items',(SELECT count(*) FROM inventory_serial_items),
  'journal_lines',(SELECT count(*) FROM journal_entry_lines),
  'journal_debit',(SELECT coalesce(sum(debit),0) FROM journal_entry_lines),
  'journal_credit',(SELECT coalesce(sum(credit),0) FROM journal_entry_lines)
)::text;
'@

function Get-DatabaseFingerprint([string]$HostName,[int]$Port,[string]$Database,[string]$User) {
    $lines = @(& $psql -X -v ON_ERROR_STOP=1 -At -h $HostName -p $Port -U $User -d $Database -c $fingerprintSql)
    if ($LASTEXITCODE -ne 0 -or $lines.Count -ne 1 -or -not $lines[0].StartsWith('{')) {
        throw 'Cannot verify the required Smartphone Store schema and financial aggregates.'
    }
    return $lines[0]
}

$priorEnv = @{}
foreach ($name in @('PGPASSWORD','PGSSLMODE','PGSSLROOTCERT','PGCONNECT_TIMEOUT')) {
    $priorEnv[$name] = [Environment]::GetEnvironmentVariable($name,'Process')
}
$sourcePassword = $null
try {
    $secure = Read-Host 'Password for the SOURCE PostgreSQL database (not stored in the script)' -AsSecureString
    $sourcePassword = ConvertTo-PlainText $secure
    if ([string]::IsNullOrWhiteSpace($sourcePassword)) { throw 'Source database password is required.' }
    $env:PGPASSWORD = $sourcePassword
    $env:PGSSLMODE = $SslMode
    $env:PGCONNECT_TIMEOUT = '10'
    if ($SslRootCert) { $env:PGSSLROOTCERT = (Resolve-Path -LiteralPath $SslRootCert).Path }
    else { Remove-Item Env:PGSSLROOTCERT -ErrorAction SilentlyContinue }

    Write-Host 'Checking source financial aggregates (source must be in maintenance/read-only mode)...'
    $before = Get-DatabaseFingerprint $SourceHost $SourcePort $SourceDbName $SourceDbUser
    Write-Host 'Exporting encrypted-in-transit backup from PostgreSQL...'
    & $pgDump -h $SourceHost -p $SourcePort -U $SourceDbUser -d $SourceDbName -F c --no-owner --no-privileges -f $file
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $file)) { throw 'Source pg_dump failed.' }
    $after = Get-DatabaseFingerprint $SourceHost $SourcePort $SourceDbName $SourceDbUser
    if ($before -cne $after) { throw 'Source data changed during export. Stop writes and retry the migration.' }
    $catalog = (& $pgRestore -l $file | Out-String)
    if ($LASTEXITCODE -ne 0 -or
        $catalog -notmatch 'TABLE DATA\s+\S+\s+sales\s' -or
        $catalog -notmatch 'TABLE DATA\s+\S+\s+journal_entry_lines\s' -or
        $catalog -notmatch 'TABLE DATA\s+\S+\s+stock_balances\s' -or
        $catalog -notmatch 'TABLE DATA\s+\S+\s+flyway_schema_history\s') {
        throw 'Archive is not a recognized Smartphone Store PostgreSQL backup.'
    }
    $hash = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
    [IO.File]::WriteAllText("$file.sha256","$hash  $([IO.Path]::GetFileName($file))`n",(New-Object Text.UTF8Encoding($false)))
    [IO.File]::WriteAllText("$file.fingerprint.json",$before,(New-Object Text.UTF8Encoding($false)))
    Write-Host "Verified source backup: $file"
    Write-Host "SHA256: $hash"
} catch {
    # A failed or inconsistent dump is unsafe to import.
    Remove-Item -LiteralPath $file -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath "$file.sha256" -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath "$file.fingerprint.json" -Force -ErrorAction SilentlyContinue
    throw
} finally {
    $sourcePassword = $null
    foreach ($name in $priorEnv.Keys) {
        [Environment]::SetEnvironmentVariable($name,$priorEnv[$name],'Process')
    }
}

if (-not $Import) {
    Write-Host 'Backup-only mode completed. Nothing was changed in the local database.'
    Write-Host 'To import, invoke this script with -Import after stopping writes on the source and backing up the destination.'
    return
}
if (-not (Test-Path -LiteralPath (Join-Path $InstallDir 'secrets\DB_PASSWORD'))) {
    throw 'Local PostgreSQL is not configured. Install Smartphone Store locally before importing.'
}
$answer = Read-Host "Type IMPORT to restore into LOCAL $DbHost/$DbName; existing local data will be replaced"
if ($answer -cne 'IMPORT') { Write-Host 'Local import cancelled; source backup kept.'; return }

# Restore-Database verifies the SHA256, performs a pre-restore local backup,
# stops the local service, and separately prompts RESTORE.
& (Join-Path $PSScriptRoot 'Restore-Database.ps1') -BackupPath $file -InstallDir $InstallDir -DbHost $DbHost -DbPort $DbPort -DbName $DbName -DbUser $DbUser
if ($LASTEXITCODE -and $LASTEXITCODE -ne 0) { throw 'Local restore failed. Inspect the target before restarting service.' }

$localPassword = Read-DbPassword $InstallDir
try {
    $env:PGPASSWORD = $localPassword
    $env:PGSSLMODE = 'disable'
    $env:PGCONNECT_TIMEOUT = '10'
    Remove-Item Env:PGSSLROOTCERT -ErrorAction SilentlyContinue
    $restored = Get-DatabaseFingerprint $DbHost $DbPort $DbName $DbUser
    if ($restored -cne $before) {
        throw 'FINANCIAL RECONCILIATION FAILED: local counts or totals differ from source. Do not use imported data.'
    }
    Write-Host 'IMPORT VERIFIED: local financial totals, stock valuation and record counts match the source.'
} finally {
    $localPassword = $null
    foreach ($name in $priorEnv.Keys) {
        [Environment]::SetEnvironmentVariable($name,$priorEnv[$name],'Process')
    }
}
