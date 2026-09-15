param(
    [int]$BackendPort = 8080,
    [int]$DbPort = 5432,
    [int]$HttpsPort = 443
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator
$failures = New-Object System.Collections.Generic.List[string]

function Test-LoopbackOnly([int]$Port,[string]$Label,[bool]$RequireListener) {
    $items = @(Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
    if ($RequireListener -and $items.Count -eq 0) {
        $failures.Add("$Label is not listening on port $Port.")
        return
    }
    $bad = @($items | Where-Object { $_.LocalAddress -notin @('127.0.0.1','::1') })
    if ($bad.Count -gt 0) {
        $addresses = ($bad | Select-Object -ExpandProperty LocalAddress -Unique) -join ', '
        $failures.Add("$Label port $Port is exposed beyond loopback: $addresses")
    }
}

Test-LoopbackOnly -Port $BackendPort -Label 'Spring backend' -RequireListener $true
Test-LoopbackOnly -Port $DbPort -Label 'PostgreSQL' -RequireListener $true

try {
    $local = Invoke-RestMethod -Uri ("http://127.0.0.1:{0}/actuator/health" -f $BackendPort) -TimeoutSec 4
    if ($local.status -ne 'UP') { $failures.Add('Local backend health did not report UP.') }
} catch { $failures.Add('Local backend health endpoint is unreachable.') }

$tailscale = Get-Command tailscale -ErrorAction SilentlyContinue
if (-not $tailscale) {
    $failures.Add('Tailscale CLI was not found.')
} else {
    try {
        $statusRaw = & $tailscale.Source status --json 2>&1
        if ($LASTEXITCODE -ne 0) { throw ($statusRaw -join [Environment]::NewLine) }
        $status = ($statusRaw -join [Environment]::NewLine) | ConvertFrom-Json
        if ($status.BackendState -ne 'Running') { $failures.Add("Tailscale BackendState is $($status.BackendState), not Running.") }
        $dnsName = if ($status.Self) { ([string]$status.Self.DNSName).TrimEnd('.') } else { '' }
        if ([string]::IsNullOrWhiteSpace($dnsName)) {
            $failures.Add('No Tailscale MagicDNS name was reported.')
        } else {
            $portSuffix = if ($HttpsPort -eq 443) { '' } else { ":$HttpsPort" }
            $url = "https://$dnsName$portSuffix"
            try {
                $remote = Invoke-RestMethod -Uri "$url/actuator/health" -TimeoutSec 6
                if ($remote.status -ne 'UP') { $failures.Add('Tailscale HTTPS health did not report UP.') }
                else { Write-Host "Tailscale HTTPS health passed: $url" }
            } catch { $failures.Add("Tailscale HTTPS endpoint is unreachable: $url") }
        }

        $serveRaw = & $tailscale.Source serve status --json 2>&1
        if ($LASTEXITCODE -ne 0) { $failures.Add('Unable to read Tailscale Serve status.') }
        elseif (($serveRaw -join '') -notmatch [regex]::Escape("127.0.0.1:$BackendPort")) {
            $failures.Add("Tailscale Serve status does not show a proxy to 127.0.0.1:$BackendPort.")
        }
    } catch { $failures.Add("Tailscale status check failed: $($_.Exception.Message)") }
}

if ($failures.Count -gt 0) {
    $failures | ForEach-Object { Write-Error $_ }
    throw "Tailscale access validation failed with $($failures.Count) issue(s)."
}
Write-Host 'Tailscale remote-access checks passed. Backend and PostgreSQL are loopback-only.'
