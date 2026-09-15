param(
    [int]$HttpsPort = 443
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator

$tailscale = Get-Command tailscale -ErrorAction SilentlyContinue
if (-not $tailscale) { throw 'Tailscale CLI was not found.' }

$output = & $tailscale.Source serve ("--https={0}" -f $HttpsPort) off 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "Failed to disable Tailscale Serve HTTPS: $($output -join [Environment]::NewLine)"
}
Write-Host "Tailscale Serve HTTPS on port $HttpsPort is disabled. Other Tailscale configuration was left unchanged."
