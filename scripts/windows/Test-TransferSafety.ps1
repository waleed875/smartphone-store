Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$transfer = Join-Path $PSScriptRoot 'Transfer-FromPostgres.ps1'
function Assert-Rejected([string]$Name,[scriptblock]$Attempt,[string]$Expected) {
    $rejected = $false
    try { & $Attempt } catch {
        if ($_.Exception.Message -notlike "*$Expected*") {
            throw "$Name failed for an unexpected reason: $($_.Exception.Message)"
        }
        $rejected = $true
    }
    if (-not $rejected) { throw "$Name was incorrectly accepted." }
    Write-Host "PASS: $Name"
}

# These run without PostgreSQL or a network and must fail BEFORE creating a backup.
Assert-Rejected 'Same source and destination is prohibited' {
    & $transfer -SourceHost localhost
} 'same local database'
Assert-Rejected 'Remote source cannot be provided as a URL' {
    & $transfer -SourceHost 'https://example.com'
} 'hostname or IPv4'
Assert-Rejected 'Unknown TLS CA is refused' {
    & $transfer -SourceHost 'db.example.com' -SslRootCert (Join-Path $PSScriptRoot 'missing-ca.crt')
} 'TLS CA certificate not found'
Assert-Rejected 'Only local database import is permitted' {
    & $transfer -SourceHost 'db.example.com' -DbHost '192.0.2.20'
} 'only accept a PostgreSQL server on the local PC'
Write-Host 'Transfer preflight safety checks passed.'
