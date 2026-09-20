param(
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 5432,
    [string]$DbName = 'smartphone_store',
    [string]$DbUser = 'smartphone_store',
    [string]$AdminUser = 'postgres'
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator
Assert-LocalDatabaseHost $DbHost

$psql = Find-PostgresTool 'psql'
$adminSecure = Read-Host "PostgreSQL administrator password for $AdminUser" -AsSecureString
$appSecure = Read-Host "Password to assign to application database user $DbUser" -AsSecureString
$adminPassword = ConvertTo-PlainText $adminSecure
$appPassword = ConvertTo-PlainText $appSecure

try {
    if ([string]::IsNullOrWhiteSpace($adminPassword)) { throw 'PostgreSQL administrator password cannot be empty.' }
    if ([string]::IsNullOrWhiteSpace($appPassword)) { throw 'Application database password cannot be empty.' }
    if ($appPassword.Length -lt 12) { throw 'Application database password must be at least 12 characters.' }

    $env:PGPASSWORD = $adminPassword

    $sql = @'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'app_user', :'app_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'app_user') \gexec
SELECT format('ALTER ROLE %I LOGIN PASSWORD %L', :'app_user', :'app_password') \gexec
SELECT format('CREATE DATABASE %I OWNER %I ENCODING ''UTF8''', :'db_name', :'app_user')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'db_name') \gexec
SELECT format('ALTER DATABASE %I OWNER TO %I', :'db_name', :'app_user') \gexec
'@

    $output = $sql | & $psql -h $DbHost -p $DbPort -U $AdminUser -d postgres -v ON_ERROR_STOP=1 -v "app_user=$DbUser" -v "app_password=$appPassword" -v "db_name=$DbName" 2>&1
    if ($LASTEXITCODE -ne 0) { throw "PostgreSQL provisioning failed: $($output -join [Environment]::NewLine)" }

    $env:PGPASSWORD = $appPassword
    $check = & $psql -h $DbHost -p $DbPort -U $DbUser -d $DbName -Atqc 'select 1' 2>&1
    if ($LASTEXITCODE -ne 0 -or (($check -join '').Trim() -ne '1')) {
        throw 'The application database user could not connect after provisioning.'
    }

    Write-Host "PostgreSQL is ready: database=$DbName user=$DbUser host=$DbHost port=$DbPort"
    Write-Host 'Use the same application database password when Install-Release.ps1 asks for PostgreSQL password.'
} finally {
    Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    $adminPassword = $null
    $appPassword = $null
}
