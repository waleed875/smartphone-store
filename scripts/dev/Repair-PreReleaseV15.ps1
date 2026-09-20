[CmdletBinding()]
param(
    [string]$ComposeFile = '',
    [string]$DbName = 'smartphone_store',
    [string]$DbUser = 'smartphone_store'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$scriptPath = $MyInvocation.MyCommand.Path
if ([string]::IsNullOrWhiteSpace($scriptPath)) { throw 'Could not determine the repair script path.' }
$scriptDir = Split-Path -Parent $scriptPath
if ([string]::IsNullOrWhiteSpace($ComposeFile)) {
    $projectRoot = (Resolve-Path (Join-Path $scriptDir '..\..')).Path
    $ComposeFile = Join-Path $projectRoot 'compose.dev.yml'
}

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw 'Docker was not found. Start Docker Desktop and run this script again.'
}
if (-not (Test-Path $ComposeFile)) { throw "Compose file not found: $ComposeFile" }

& docker compose -f $ComposeFile up -d postgres
if ($LASTEXITCODE -ne 0) { throw 'Could not start the development PostgreSQL container.' }

function Invoke-Psql([string]$Sql) {
    $result = & docker compose -f $ComposeFile exec -T postgres psql -U $DbUser -d $DbName -v ON_ERROR_STOP=1 -Atqc $Sql 2>&1
    if ($LASTEXITCODE -ne 0) { throw "PostgreSQL command failed: $($result -join [Environment]::NewLine)" }
    return (($result -join [Environment]::NewLine).Trim())
}

$history = Invoke-Psql "SELECT coalesce(script,'') || '|' || coalesce(checksum::text,'') FROM flyway_schema_history WHERE version='15' AND success=true ORDER BY installed_rank DESC LIMIT 1;"
if ([string]::IsNullOrWhiteSpace($history)) {
    Write-Host 'No applied Flyway V15 was found. Nothing to repair.'
    exit 0
}

$parts = $history -split '\|',2
$scriptName = $parts[0]
$checksum = if ($parts.Count -gt 1) { $parts[1] } else { '' }

if ($scriptName -eq 'V15__purchase_draft_hardening.sql') {
    Write-Host 'Flyway V15 is already the purchase-draft hardening migration. Nothing to repair.'
    exit 0
}

if ($scriptName -ne 'V15__inventory_adjustments.sql' -and $checksum -ne '345919426') {
    throw "V15 is not the known pre-release inventory-adjustment migration (script=$scriptName checksum=$checksum). Refusing automatic changes."
}

$tableExists = Invoke-Psql "SELECT CASE WHEN to_regclass('public.inventory_adjustments') IS NULL THEN '0' ELSE '1' END;"
$adjustmentRows = 0
if ($tableExists -eq '1') {
    $adjustmentRows = [int](Invoke-Psql 'SELECT count(*) FROM inventory_adjustments;')
}
$journalRows = [int](Invoke-Psql "SELECT count(*) FROM journal_entries WHERE source_type='INVENTORY_ADJUSTMENT';")
$accountUsage = [int](Invoke-Psql "SELECT count(*) FROM journal_entry_lines WHERE account_code='4195';")

if ($adjustmentRows -gt 0 -or $journalRows -gt 0 -or $accountUsage -gt 0) {
    throw "The old V15 has real inventory-adjustment data (adjustments=$adjustmentRows journals=$journalRows accountLines=$accountUsage). No data was changed. Do not use Flyway repair; migrate these records explicitly."
}

$sql = @'
BEGIN;

DROP TABLE IF EXISTS inventory_adjustments;

DELETE FROM accounts
WHERE code='4195'
  AND system_account=true
  AND NOT EXISTS (SELECT 1 FROM journal_entry_lines WHERE account_code='4195');

ALTER TABLE journal_entries DROP CONSTRAINT IF EXISTS journal_entries_source_type_check;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_source_type_check CHECK (source_type IN (
 'OPENING_STOCK','PURCHASE_RECEIPT','SUPPLIER_PAYMENT','PURCHASE_RETURN','SALE','CUSTOMER_PAYMENT','SALE_RETURN',
 'EXPENSE','CASH_ADJUSTMENT','CASH_VARIANCE','MANUAL_JOURNAL'
));

DELETE FROM flyway_schema_history
WHERE version='15'
  AND success=true
  AND (script='V15__inventory_adjustments.sql' OR checksum=345919426);

COMMIT;
'@

$result = $sql | & docker compose -f $ComposeFile exec -T postgres psql -U $DbUser -d $DbName -v ON_ERROR_STOP=1 2>&1
if ($LASTEXITCODE -ne 0) { throw "V15 compatibility repair failed: $($result -join [Environment]::NewLine)" }

Write-Host 'Old pre-release V15 inventory-adjustment migration was safely removed from the development database.'
Write-Host 'No inventory-adjustment business data existed, so no business records were deleted.'
Write-Host 'Start the backend again. Flyway will now apply V15__purchase_draft_hardening.sql normally.'
