[CmdletBinding()]
param(
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore'),
    [string]$ServiceId = 'SmartphoneStoreBackend',
    [int]$BackendPort = 8080,
    [int]$DbPort = 5432,
    [string]$BackupTaskName = 'SmartphoneStore-DailyBackup',
    [int]$MaxBackupAgeHours = 48,
    [switch]$IncludeTailscale,
    [switch]$PrepareRestart,
    [switch]$VerifyAfterRestart,
    [string]$ReportDir = ''
)

. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator

if ($PrepareRestart -and $VerifyAfterRestart) { throw 'Use either -PrepareRestart or -VerifyAfterRestart, not both.' }
if ($MaxBackupAgeHours -lt 1 -or $MaxBackupAgeHours -gt 8760) { throw 'MaxBackupAgeHours must be between 1 and 8760.' }
if ([string]::IsNullOrWhiteSpace($ReportDir)) { $ReportDir = Join-Path $InstallDir 'validation' }
New-Item -ItemType Directory -Force -Path $ReportDir | Out-Null

$results = New-Object System.Collections.Generic.List[object]
function Add-Result([string]$Name,[string]$Status,[string]$Details) {
    $results.Add([pscustomobject]@{ name=$Name; status=$Status; details=$Details })
    $prefix = "[$Status]"
    if ($Status -eq 'FAIL') { Write-Warning "$prefix $Name - $Details" }
    else { Write-Host "$prefix $Name - $Details" }
}

function Invoke-Validation([string]$Name,[scriptblock]$Action) {
    try {
        $output = (& $Action 2>&1 | Out-String).Trim()
        if ([string]::IsNullOrWhiteSpace($output)) { $output = 'Passed.' }
        Add-Result $Name 'PASS' $output
    } catch {
        Add-Result $Name 'FAIL' $_.Exception.Message
    }
}

$productionCheck = Join-Path $PSScriptRoot 'Test-ProductionReadiness.ps1'
Invoke-Validation 'Production readiness' {
    & $productionCheck -InstallDir $InstallDir -DbPort $DbPort -ServiceId $ServiceId
}

Invoke-Validation 'Windows service automatic startup' {
    $escaped = $ServiceId.Replace("'","''")
    $service = Get-CimInstance Win32_Service -Filter "Name='$escaped'"
    if (-not $service) { throw "Service $ServiceId is not installed." }
    if ($service.StartMode -ne 'Auto') { throw "Service start mode is $($service.StartMode), expected Auto." }
    if ($service.State -ne 'Running') { throw "Service state is $($service.State), expected Running." }
    "Service $ServiceId is Running with automatic startup."
}

Invoke-Validation 'Daily backup scheduled task' {
    $task = Get-ScheduledTask -TaskName $BackupTaskName -ErrorAction Stop
    if ($task.State -eq 'Disabled') { throw "Scheduled task $BackupTaskName is disabled." }
    "Task $BackupTaskName is installed; state=$($task.State)."
}

Invoke-Validation 'Latest backup checksum and age' {
    $backupDir = Join-Path $InstallDir 'backups'
    if (-not (Test-Path $backupDir)) { throw "Backup directory does not exist: $backupDir" }
    $latest = Get-ChildItem $backupDir -Filter 'smartphone-store-*.dump' -File | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
    if (-not $latest) { throw 'No PostgreSQL backup dump was found.' }
    $ageHours = ((Get-Date).ToUniversalTime() - $latest.LastWriteTimeUtc).TotalHours
    if ($ageHours -gt $MaxBackupAgeHours) { throw ("Latest backup is {0:N1} hours old; maximum allowed is {1}." -f $ageHours,$MaxBackupAgeHours) }
    $sidecar = "$($latest.FullName).sha256"
    if (-not (Test-Path $sidecar)) { throw "Checksum sidecar is missing: $sidecar" }
    $expected = ((Get-Content $sidecar -Raw).Trim() -split '\s+')[0].ToLowerInvariant()
    $actual = (Get-FileHash -Path $latest.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($expected -ne $actual) { throw "Backup checksum mismatch for $($latest.Name)." }
    ("{0}; age={1:N1}h; SHA-256 verified." -f $latest.Name,$ageHours)
}

if ($IncludeTailscale) {
    $tailscaleCheck = Join-Path $PSScriptRoot 'Test-TailscaleAccess.ps1'
    Invoke-Validation 'Tailscale HTTPS and loopback exposure' {
        & $tailscaleCheck -BackendPort $BackendPort -DbPort $DbPort
    }
} else {
    Add-Result 'Tailscale HTTPS and loopback exposure' 'SKIP' 'Run again with -IncludeTailscale on the store PC when remote phone access is enabled.'
}

$markerPath = Join-Path $ReportDir 'restart-baseline.json'
if ($PrepareRestart) {
    Invoke-Validation 'Restart baseline recorded' {
        $os = Get-CimInstance Win32_OperatingSystem
        $marker = [ordered]@{
            createdAtUtc = [DateTime]::UtcNow.ToString('o')
            bootAtUtc = $os.LastBootUpTime.ToUniversalTime().ToString('o')
            machine = $env:COMPUTERNAME
            serviceId = $ServiceId
            backendPort = $BackendPort
        }
        $marker | ConvertTo-Json | Set-Content -Encoding UTF8 $markerPath
        "Baseline saved to $markerPath. Restart Windows, then run this script with -VerifyAfterRestart."
    }
}

if ($VerifyAfterRestart) {
    Invoke-Validation 'Windows reboot and service recovery' {
        if (-not (Test-Path $markerPath)) { throw "Restart baseline is missing: $markerPath. Run with -PrepareRestart before restarting Windows." }
        $marker = Get-Content $markerPath -Raw | ConvertFrom-Json
        if ($marker.machine -ne $env:COMPUTERNAME) { throw 'Restart baseline belongs to another machine.' }
        $os = Get-CimInstance Win32_OperatingSystem
        $boot = $os.LastBootUpTime.ToUniversalTime()
        $baselineCreated = [DateTime]::Parse([string]$marker.createdAtUtc).ToUniversalTime()
        if ($boot -le $baselineCreated) { throw 'Windows has not rebooted since the validation baseline was recorded.' }
        $service = Get-Service -Name $ServiceId -ErrorAction Stop
        if ($service.Status -ne 'Running') { throw "Service $ServiceId did not recover after reboot; status=$($service.Status)." }
        $health = Invoke-RestMethod -Uri ("http://127.0.0.1:{0}/actuator/health" -f $BackendPort) -TimeoutSec 5
        if ($health.status -ne 'UP') { throw 'Backend health is not UP after reboot.' }
        "Reboot verified; boot=$($boot.ToString('o')); service and backend health recovered."
    }
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$jsonPath = Join-Path $ReportDir "field-validation-$stamp.json"
$mdPath = Join-Path $ReportDir "field-validation-$stamp.md"
$failCount = @($results | Where-Object status -eq 'FAIL').Count
$passCount = @($results | Where-Object status -eq 'PASS').Count
$skipCount = @($results | Where-Object status -eq 'SKIP').Count
$report = [ordered]@{
    generatedAtUtc = [DateTime]::UtcNow.ToString('o')
    machine = $env:COMPUTERNAME
    installDir = $InstallDir
    serviceId = $ServiceId
    pass = $passCount
    fail = $failCount
    skipped = $skipCount
    results = $results
    manualEvidenceRequired = @(
        'Electron interactive login/navigation on the real store PC',
        'USB barcode plus IMEI/Serial rapid-scan test',
        'Phone camera/POS/session test through Tailscale HTTPS',
        '80mm receipt printer test when a printer is part of the store setup',
        'Limited-permission user visibility/authorization test',
        'Restore drill on a disposable copy of real store data'
    )
}
$report | ConvertTo-Json -Depth 6 | Set-Content -Encoding UTF8 $jsonPath

$lines = New-Object System.Collections.Generic.List[string]
$lines.Add('# Smartphone Store - Field Validation Report')
$lines.Add('')
$lines.Add("- Generated UTC: $($report.generatedAtUtc)")
$lines.Add("- Machine: $($report.machine)")
$lines.Add("- Automatic results: PASS=$passCount, FAIL=$failCount, SKIP=$skipCount")
$lines.Add('')
$lines.Add('## Automatic checks')
$lines.Add('')
foreach ($item in $results) {
    $safeDetails = ([string]$item.details).Replace("`r",' ').Replace("`n",' ')
    $lines.Add("- **$($item.status)** - $($item.name): $safeDetails")
}
$lines.Add('')
$lines.Add('## Manual evidence still required')
$lines.Add('')
foreach ($item in $report.manualEvidenceRequired) { $lines.Add("- [ ] $item") }
$lines.Add('')
$lines.Add('Do not mark the release production-verified until all automatic checks pass and each manual item is documented.')
[IO.File]::WriteAllLines($mdPath,$lines,(New-Object Text.UTF8Encoding($false)))

Write-Host "Field validation reports:"
Write-Host "  $jsonPath"
Write-Host "  $mdPath"
if ($failCount -gt 0) { throw "Field validation failed with $failCount automatic issue(s)." }
Write-Host 'Automatic field validation passed for the checks that were selected.'
