param(
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore'),
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 5432,
    [string]$DbName = 'smartphone_store',
    [string]$DbUser = 'smartphone_store',
    [string]$ServiceId = 'SmartphoneStoreBackend'
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-LocalDatabaseHost $DbHost
$failures = New-Object System.Collections.Generic.List[string]

function Assert-LoopbackListener([int]$Port,[string]$Label) {
    $listeners = @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
    $bad = @($listeners | Where-Object { $_.LocalAddress -notin @('127.0.0.1','::1') })
    if ($bad.Count -gt 0) {
        $addresses = ($bad | Select-Object -ExpandProperty LocalAddress -Unique) -join ', '
        $failures.Add("$Label port $Port is listening beyond loopback: $addresses")
    }
}

try {
    $java = Find-StoreJava -InstallDir $InstallDir
    $version = (& $java -version 2>&1 | Select-Object -First 1) -join ''
    if ($version -notmatch '"21(\.|\")') { $failures.Add("Java 21 required; found $version") }
} catch { $failures.Add('Private Java 21 runtime is missing from installation.') }

$appJar = Join-Path $InstallDir 'app.jar'
$secretPath = Join-Path $InstallDir 'secrets\DB_PASSWORD'
if (-not (Test-Path $appJar)) { $failures.Add("Missing app.jar: $appJar") }
if (-not (Test-Path $secretPath)) { $failures.Add("Missing DB secret: $secretPath") }
elseif ((Get-Item $secretPath).Length -eq 0) { $failures.Add('DB secret file is empty.') }

try { $psql = Find-PostgresTool 'psql' } catch { $psql=$null; $failures.Add($_.Exception.Message) }
try { [void](Find-PostgresTool 'pg_dump') } catch { $failures.Add($_.Exception.Message) }
try { [void](Find-PostgresTool 'pg_restore') } catch { $failures.Add($_.Exception.Message) }

if ($psql -and (Test-Path $secretPath)) {
    $password = Read-DbPassword $InstallDir
    try {
        $env:PGPASSWORD = $password
        $output = & $psql -h $DbHost -p $DbPort -U $DbUser -d $DbName -Atqc 'select 1' 2>&1
        if ($LASTEXITCODE -ne 0 -or (($output -join '').Trim() -ne '1')) { $failures.Add('PostgreSQL connectivity check failed.') }
    } finally { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue; $password=$null }
}

Assert-LoopbackListener -Port $DbPort -Label 'PostgreSQL'

$service = Get-Service -Name $ServiceId -ErrorAction SilentlyContinue
if (-not $service) { Write-Warning "Windows service '$ServiceId' is not installed yet." }
elseif ($service.Status -ne 'Running') { $failures.Add("Service $ServiceId is installed but not running.") }
else {
    try {
        $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/actuator/health' -TimeoutSec 3
        if ($health.status -ne 'UP') { $failures.Add('Backend health endpoint did not report UP.') }
    } catch { $failures.Add('Backend health endpoint is unreachable.') }
    Assert-LoopbackListener -Port 8080 -Label 'Spring backend'
}

if ($failures.Count -gt 0) {
    $failures | ForEach-Object { Write-Error $_ }
    throw "Production readiness failed with $($failures.Count) issue(s)."
}
Write-Host 'Production readiness checks passed for the components that are installed.'
