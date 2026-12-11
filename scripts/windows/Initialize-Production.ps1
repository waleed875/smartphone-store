param(
    [Parameter(Mandatory=$true)][string]$JarPath,
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore'),
    [string]$DbHost = '127.0.0.1',
    [int]$DbPort = 5432,
    [string]$DbName = 'smartphone_store',
    [string]$DbUser = 'smartphone_store',
    [string]$AdminUsername = 'admin',
    [string]$AdminDisplayName = 'مدير النظام'
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator
Assert-LocalDatabaseHost $DbHost

$resolvedJar = (Resolve-Path $JarPath).Path
$bundleDir = Split-Path $PSScriptRoot -Parent
$java = Find-StoreJava -InstallDir $InstallDir -BundleDir $bundleDir
$javaVersion = (& $java --version | Select-Object -First 1) -join ''
if ($javaVersion -notmatch '^(?:openjdk|java)\s+21(?:\.|\s|$)') { throw "Java 21 is required. Found: $javaVersion" }

$secretsDir = Join-Path $InstallDir 'secrets'
$logsDir = Join-Path $InstallDir 'logs'
$backupsDir = Join-Path $InstallDir 'backups'
$scriptsDir = Join-Path $InstallDir 'scripts'
New-Item -ItemType Directory -Force -Path $InstallDir,$secretsDir,$logsDir,$backupsDir,$scriptsDir | Out-Null
$bundleRuntime = Join-Path $bundleDir 'runtime'
$installedJava = Join-Path $InstallDir 'runtime\bin\java.exe'
if (-not (Test-Path -LiteralPath $installedJava)) {
    if (-not (Test-Path (Join-Path $bundleRuntime 'bin\java.exe'))) { throw 'Private Java runtime missing from release.' }
    Copy-Item $bundleRuntime (Join-Path $InstallDir 'runtime') -Recurse -Force
}
$java = Find-StoreJava -InstallDir $InstallDir
Copy-Item $resolvedJar (Join-Path $InstallDir 'app.jar') -Force
Get-ChildItem $PSScriptRoot -Filter '*.ps1' -File | Copy-Item -Destination $scriptsDir -Force

$dbSecure = Read-Host 'PostgreSQL password' -AsSecureString
$adminSecure = Read-Host 'Initial OWNER password (minimum 12 characters)' -AsSecureString
$dbPassword = ConvertTo-PlainText $dbSecure
$adminPassword = ConvertTo-PlainText $adminSecure
try {
    if ([string]::IsNullOrWhiteSpace($dbPassword)) { throw 'PostgreSQL password cannot be empty.' }
    if ($adminPassword.Length -lt 12) { throw 'Initial OWNER password must be at least 12 characters.' }
    if ([Text.Encoding]::UTF8.GetByteCount($adminPassword) -gt 72) { throw 'Initial OWNER password must be at most 72 UTF-8 bytes.' }

    $secretPath = Join-Path $secretsDir 'DB_PASSWORD'
    [IO.File]::WriteAllText($secretPath,$dbPassword,(New-Object Text.UTF8Encoding($false)))
    Protect-SecretFile $secretPath

    $env:DB_URL = "jdbc:postgresql://${DbHost}:${DbPort}/${DbName}"
    $env:DB_USERNAME = $DbUser
    $env:DB_PASSWORD = $dbPassword
    $env:APP_BOOTSTRAP_ADMIN_USERNAME = $AdminUsername
    $env:APP_BOOTSTRAP_ADMIN_DISPLAY_NAME = $AdminDisplayName
    $env:APP_BOOTSTRAP_ADMIN_PASSWORD = $adminPassword
    $env:APP_LOG_FILE = (Join-Path $logsDir 'bootstrap.log')

    $appJar = Join-Path $InstallDir 'app.jar'
    $process = Start-Process -FilePath $java -ArgumentList @('-jar',"`"$appJar`"",'--spring.profiles.active=prod') -PassThru -WindowStyle Hidden
    $ready = $false
    try {
        for ($i=0; $i -lt 60; $i++) {
            if ($process.HasExited) { throw "Backend exited during bootstrap with code $($process.ExitCode). Check $env:APP_LOG_FILE" }
            try {
                $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/actuator/health' -TimeoutSec 2
                if ($health.status -eq 'UP') { $ready = $true; break }
            } catch { }
            Start-Sleep -Seconds 1
        }
        if (-not $ready) { throw 'Backend did not become healthy during initialization.' }
    } finally {
        if (-not $process.HasExited) { Stop-Process -Id $process.Id -Force }
        $process.WaitForExit()
    }
} finally {
    $dbPassword = $null; $adminPassword = $null
    Remove-Item Env:DB_URL,Env:DB_USERNAME,Env:DB_PASSWORD,Env:APP_BOOTSTRAP_ADMIN_USERNAME,Env:APP_BOOTSTRAP_ADMIN_DISPLAY_NAME,Env:APP_BOOTSTRAP_ADMIN_PASSWORD,Env:APP_LOG_FILE -ErrorAction SilentlyContinue
}

Write-Host "Production files initialized in $InstallDir"
Write-Host 'The OWNER bootstrap password was used only for the temporary initialization process and was not written to disk.'
Write-Host 'Maintenance scripts were copied into the installation scripts directory.'
Write-Host 'Next: install the Windows service with Install-Service.ps1 and a reviewed WinSW executable.'
