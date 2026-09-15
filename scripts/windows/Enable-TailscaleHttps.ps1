param(
    [int]$BackendPort = 8080,
    [int]$HttpsPort = 443,
    [switch]$SkipHttpsProbe
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator

$tailscale = Get-Command tailscale -ErrorAction SilentlyContinue
if (-not $tailscale) { throw 'Tailscale CLI was not found. Install Tailscale for Windows and sign in first.' }

try {
    $health = Invoke-RestMethod -Uri ("http://127.0.0.1:{0}/actuator/health" -f $BackendPort) -TimeoutSec 4
    if ($health.status -ne 'UP') { throw 'Backend did not report UP.' }
} catch {
    throw "The local backend is not healthy on 127.0.0.1:$BackendPort. Start the Smartphone Store service first. $($_.Exception.Message)"
}

$listeners = @(Get-NetTCPConnection -LocalPort $BackendPort -State Listen -ErrorAction SilentlyContinue)
$unsafe = @($listeners | Where-Object { $_.LocalAddress -notin @('127.0.0.1','::1') })
if ($unsafe.Count -gt 0) {
    throw "Backend port $BackendPort is listening on a non-loopback address. Refusing to publish it through Tailscale Serve."
}

$statusRaw = & $tailscale.Source status --json 2>&1
if ($LASTEXITCODE -ne 0) { throw "Unable to read Tailscale status: $($statusRaw -join [Environment]::NewLine)" }
$status = ($statusRaw -join [Environment]::NewLine) | ConvertFrom-Json
if ($status.BackendState -ne 'Running') { throw "Tailscale is not connected. BackendState=$($status.BackendState)" }
if (-not $status.Self -or [string]::IsNullOrWhiteSpace([string]$status.Self.DNSName)) {
    throw 'Tailscale did not report a MagicDNS name for this PC. Enable MagicDNS and reconnect.'
}
$dnsName = ([string]$status.Self.DNSName).TrimEnd('.')

$args = @('serve','--bg','--yes',("--https={0}" -f $HttpsPort),("http://127.0.0.1:{0}" -f $BackendPort))
$serveOutput = & $tailscale.Source @args 2>&1
if ($LASTEXITCODE -ne 0) {
    $detail = $serveOutput -join [Environment]::NewLine
    throw "Tailscale Serve failed. Ensure HTTPS certificates are enabled for the tailnet and retry. Details: $detail"
}

$portSuffix = if ($HttpsPort -eq 443) { '' } else { ":$HttpsPort" }
$url = "https://$dnsName$portSuffix"

if (-not $SkipHttpsProbe) {
    $ok = $false
    for ($attempt = 1; $attempt -le 6; $attempt++) {
        try {
            $remoteHealth = Invoke-RestMethod -Uri "$url/actuator/health" -TimeoutSec 5
            if ($remoteHealth.status -eq 'UP') { $ok = $true; break }
        } catch {
            if ($attempt -lt 6) { Start-Sleep -Seconds 2 }
        }
    }
    if (-not $ok) {
        throw "Serve was configured, but the HTTPS health probe failed: $url/actuator/health. Check MagicDNS, HTTPS certificates, and tailnet access policy."
    }
}

Write-Host 'Tailscale HTTPS access is enabled for the tailnet only.'
Write-Host "Open on the phone: $url"
Write-Host 'The Spring backend remains on localhost; PostgreSQL is not published by this command.'
Write-Host 'Do not use `tailscale funnel` for this application.'
