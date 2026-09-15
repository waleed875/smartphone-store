param(
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore'),
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 5432,
    [string]$DbName = 'smartphone_store',
    [string]$DbUser = 'smartphone_store',
    [int]$RetentionDays = 30
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-LocalDatabaseHost $DbHost
if ($RetentionDays -lt 1 -or $RetentionDays -gt 3650) { throw 'RetentionDays must be between 1 and 3650.' }

$pgDump = Find-PostgresTool 'pg_dump'
$password = Read-DbPassword $InstallDir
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
