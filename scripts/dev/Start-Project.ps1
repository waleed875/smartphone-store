[CmdletBinding()]
param(
    [switch]$Stop,
    [switch]$NoDesktop
)

$ErrorActionPreference = 'Stop'
$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$ComposeFile = Join-Path $ProjectRoot 'compose.dev.yml'
$FrontendDir = Join-Path $ProjectRoot 'frontend'
$BackendDir = Join-Path $ProjectRoot 'backend'
$DesktopDir = Join-Path $ProjectRoot 'desktop'
$LocalEnvFile = Join-Path $ProjectRoot '.env.dev.local'
$RunDir = Join-Path $env:TEMP 'smartphone-store-dev'

function Write-Step([string]$Message) {
    Write-Host "`n==> $Message" -ForegroundColor Cyan
}

function Assert-Command([string]$Name, [string]$Hint) {
    if (-not (Get-Command $Name -ErrorAction SilentlyContinue)) {
        throw "Missing required command '$Name'. $Hint"
    }
}

function Test-Http([string]$Url) {
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 2
        return ($response.StatusCode -ge 200 -and $response.StatusCode -lt 500)
    }
    catch {
        return $false
    }
}

function Save-Pid([string]$Name, [int]$PidValue) {
    if (-not (Test-Path $RunDir)) {
        New-Item -ItemType Directory -Path $RunDir -Force | Out-Null
    }
    Set-Content -Path (Join-Path $RunDir "$Name.pid") -Value $PidValue -Encoding ascii
}

function Start-DevTerminal([string]$Name, [string]$WorkingDirectory, [string]$Command) {
    $cmdLine = "title Smartphone Store - $Name && cd /d `"$WorkingDirectory`" && $Command"
    $process = Start-Process -FilePath 'cmd.exe' -ArgumentList @('/k', $cmdLine) -PassThru
    Save-Pid -Name $Name -PidValue $process.Id
    return $process
}

function Stop-SavedProcesses {
    if (-not (Test-Path $RunDir)) {
        return
    }

    Get-ChildItem -Path $RunDir -Filter '*.pid' -File -ErrorAction SilentlyContinue | ForEach-Object {
        $pidText = (Get-Content $_.FullName -Raw).Trim()
        if ($pidText -match '^\d+$') {
            $savedPid = [int]$pidText
            $process = Get-Process -Id $savedPid -ErrorAction SilentlyContinue
            if ($process) {
                Write-Host "Stopping process tree $savedPid ($($_.BaseName))..."
                & taskkill.exe /PID $savedPid /T /F 2>$null | Out-Null
            }
        }
        Remove-Item $_.FullName -Force -ErrorAction SilentlyContinue
    }
}

function Import-LocalEnv {
    if (-not (Test-Path $LocalEnvFile)) {
        return
    }

    Get-Content $LocalEnvFile | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith('#') -and $line -match '^([^=]+)=(.*)$') {
            $name = $matches[1].Trim()
            $value = $matches[2]
            [Environment]::SetEnvironmentVariable($name, $value, 'Process')
        }
    }
}

function ConvertTo-PlainText([Security.SecureString]$SecureValue) {
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($SecureValue)
    try {
        return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
    }
    finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
    }
}

function Ensure-LocalEnvironment {
    Import-LocalEnv

    $env:DB_URL = 'jdbc:postgresql://127.0.0.1:5432/smartphone_store'
    $env:DB_USERNAME = 'smartphone_store'
    $env:DB_PASSWORD = 'smartphone_store'
    $env:APP_BOOTSTRAP_ADMIN_USERNAME = 'admin'
    $env:APP_BOOTSTRAP_ADMIN_DISPLAY_NAME = 'مدير النظام'
    $env:SERVER_ADDRESS = '127.0.0.1'
    $env:SERVER_PORT = '8080'
    $env:VITE_PREVIEW_MODE = $null

    if ([string]::IsNullOrWhiteSpace($env:APP_BOOTSTRAP_ADMIN_PASSWORD)) {
        Write-Host ''
        Write-Host 'First local run: choose a password for the admin account.' -ForegroundColor Yellow
        Write-Host 'It will be stored only in .env.dev.local (ignored by Git).' -ForegroundColor DarkYellow
        $securePassword = Read-Host 'Admin password' -AsSecureString
        $plainPassword = ConvertTo-PlainText $securePassword
        if ([string]::IsNullOrWhiteSpace($plainPassword)) {
            throw 'Admin password cannot be empty.'
        }
        $env:APP_BOOTSTRAP_ADMIN_PASSWORD = $plainPassword

        @(
            '# Local development only. This file is ignored by Git.'
            'APP_BOOTSTRAP_ADMIN_USERNAME=admin'
            "APP_BOOTSTRAP_ADMIN_PASSWORD=$plainPassword"
        ) | Set-Content -Path $LocalEnvFile -Encoding utf8
    }
}

function Set-TailscaleAllowedHost {
    $tailscale = Get-Command tailscale -ErrorAction SilentlyContinue
    if (-not $tailscale) {
        return
    }

    try {
        $statusRaw = & $tailscale.Source status --json 2>$null
        if ($LASTEXITCODE -ne 0) { return }
        $status = ($statusRaw -join [Environment]::NewLine) | ConvertFrom-Json
        if ($status.BackendState -ne 'Running' -or -not $status.Self) { return }
        $dnsName = ([string]$status.Self.DNSName).TrimEnd('.')
        if ([string]::IsNullOrWhiteSpace($dnsName)) { return }
        $env:VITE_ALLOWED_HOSTS = $dnsName
        Write-Host "Vite will allow Tailscale host: $dnsName" -ForegroundColor Green
    }
    catch {
        Write-Host 'Tailscale detected but its DNS name could not be read. Local development will continue.' -ForegroundColor Yellow
    }
}

function Show-PostgresDiagnostics {
    Write-Host ''
    Write-Host 'PostgreSQL container status:' -ForegroundColor Yellow
    & docker compose -f $ComposeFile ps postgres
    Write-Host ''
    Write-Host 'Last PostgreSQL log lines:' -ForegroundColor Yellow
    & docker compose -f $ComposeFile logs --tail 80 postgres
}

function Wait-ForPostgres {
    Write-Step 'Waiting for PostgreSQL 18'
    for ($i = 0; $i -lt 45; $i++) {
        $containerId = (& docker compose -f $ComposeFile ps -q postgres 2>$null | Select-Object -First 1)
        if ([string]::IsNullOrWhiteSpace($containerId)) {
            Show-PostgresDiagnostics
            throw 'PostgreSQL container was not created.'
        }

        $running = (& docker inspect -f '{{.State.Running}}' $containerId 2>$null).Trim()
        if ($running -ne 'true') {
            Show-PostgresDiagnostics
            throw 'PostgreSQL container stopped during startup. See the log above.'
        }

        & docker compose -f $ComposeFile exec -T postgres pg_isready -U smartphone_store -d smartphone_store *> $null
        if ($LASTEXITCODE -eq 0) {
            Write-Host 'PostgreSQL is ready.' -ForegroundColor Green
            return
        }
        Start-Sleep -Seconds 2
    }
    Show-PostgresDiagnostics
    throw 'PostgreSQL did not become ready in time.'
}

function Wait-ForHttp([string]$Name, [string]$Url, [int]$Attempts) {
    Write-Step "Waiting for $Name"
    for ($i = 0; $i -lt $Attempts; $i++) {
        if (Test-Http $Url) {
            Write-Host "$Name is ready: $Url" -ForegroundColor Green
            return
        }
        Start-Sleep -Seconds 2
    }
    throw "$Name did not become ready at $Url. Check its terminal window for the error."
}

if ($Stop) {
    Write-Step 'Stopping Smartphone Store development services'
    Stop-SavedProcesses
    if (Get-Command docker -ErrorAction SilentlyContinue) {
        & docker compose -f $ComposeFile down
    }
    Write-Host 'Stopped. PostgreSQL data volume was preserved.' -ForegroundColor Green
    exit 0
}

Write-Host 'Smartphone Store - full local development launcher' -ForegroundColor Green
Write-Host "Project: $ProjectRoot"

Write-Step 'Checking required tools'
Assert-Command 'docker' 'Install Docker Desktop and make sure it is running.'
Assert-Command 'java' 'Install Java 21.'
Assert-Command 'mvn' 'Install Maven 3.9 or newer.'
Assert-Command 'node' 'Install Node.js 24.'
Assert-Command 'npm' 'npm should be installed with Node.js 24.'

& docker info *> $null
if ($LASTEXITCODE -ne 0) {
    throw 'Docker Desktop is installed but the Docker engine is not running.'
}

Ensure-LocalEnvironment
Set-TailscaleAllowedHost

Write-Step 'Starting PostgreSQL'
& docker compose -f $ComposeFile up -d postgres
if ($LASTEXITCODE -ne 0) {
    Show-PostgresDiagnostics
    throw 'docker compose failed to start PostgreSQL.'
}
Wait-ForPostgres

if (-not (Test-Path (Join-Path $FrontendDir 'node_modules'))) {
    Write-Step 'Installing frontend dependencies (first run only)'
    Push-Location $FrontendDir
    try {
        & npm install --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw 'Frontend npm install failed.' }
    }
    finally {
        Pop-Location
    }
}

if (-not $NoDesktop -and -not (Test-Path (Join-Path $DesktopDir 'node_modules'))) {
    Write-Step 'Installing Electron dependencies (first run only)'
    Push-Location $DesktopDir
    try {
        & npm install --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw 'Desktop npm install failed.' }
    }
    finally {
        Pop-Location
    }
}

if (-not (Test-Http 'http://127.0.0.1:8080/actuator/health')) {
    Write-Step 'Starting Spring Boot backend'
    Start-DevTerminal -Name 'backend' -WorkingDirectory $BackendDir -Command 'mvn clean spring-boot:run' | Out-Null
}
else {
    Write-Host 'Backend is already running on port 8080.' -ForegroundColor Yellow
}
Wait-ForHttp -Name 'Backend' -Url 'http://127.0.0.1:8080/actuator/health' -Attempts 120

if (-not (Test-Http 'http://127.0.0.1:5173/')) {
    Write-Step 'Starting React/Vite frontend'
    $frontendCommand = if ([string]::IsNullOrWhiteSpace($env:VITE_ALLOWED_HOSTS)) {
        'npm run dev'
    } else {
        "set VITE_ALLOWED_HOSTS=$($env:VITE_ALLOWED_HOSTS) && npm run dev"
    }
    Start-DevTerminal -Name 'frontend' -WorkingDirectory $FrontendDir -Command $frontendCommand | Out-Null
}
else {
    Write-Host 'Frontend is already running on port 5173.' -ForegroundColor Yellow
}
Wait-ForHttp -Name 'Frontend' -Url 'http://127.0.0.1:5173/' -Attempts 60

if (-not $NoDesktop) {
    Write-Step 'Starting Electron desktop application'
    Start-DevTerminal -Name 'desktop' -WorkingDirectory $DesktopDir -Command 'npm run start:dev' | Out-Null
    Start-Sleep -Seconds 2
}
else {
    Start-Process 'http://127.0.0.1:5173/'
}

Write-Host ''
Write-Host 'Smartphone Store is running.' -ForegroundColor Green
Write-Host 'Frontend: http://127.0.0.1:5173/'
Write-Host 'Backend:  http://127.0.0.1:8080/'
Write-Host 'Health:   http://127.0.0.1:8080/actuator/health'
if (-not [string]::IsNullOrWhiteSpace($env:VITE_ALLOWED_HOSTS)) {
    Write-Host "Tailscale host allowed by Vite: $($env:VITE_ALLOWED_HOSTS)"
}
Write-Host 'Login username: admin'
Write-Host 'Login password: the value stored in .env.dev.local'
Write-Host ''
Write-Host 'To stop everything, run: START-PROJECT.cmd stop' -ForegroundColor Cyan
