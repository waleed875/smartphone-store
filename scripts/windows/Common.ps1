Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Test-IsWindows {
    return $env:OS -eq 'Windows_NT'
}

function Assert-Administrator {
    if (-not (Test-IsWindows)) { return }
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object Security.Principal.WindowsPrincipal($identity)
    if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        throw 'Run this PowerShell session as Administrator.'
    }
}

function ConvertTo-PlainText([Security.SecureString]$Secure) {
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
}

function Assert-LocalDatabaseHost([string]$HostName) {
    if ($HostName -notin @('127.0.0.1','localhost','::1')) {
        throw 'Production scripts only accept a PostgreSQL server on the local PC.'
    }
}

function Find-PostgresTool([string]$Name) {
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }

    if (Test-IsWindows) {
        $programFiles = $env:ProgramFiles
        if (-not [string]::IsNullOrWhiteSpace($programFiles)) {
            $root = Join-Path $programFiles 'PostgreSQL'
            if (Test-Path $root) {
                $candidate = Get-ChildItem $root -Directory | Sort-Object Name -Descending | ForEach-Object {
                    Join-Path $_.FullName ("bin\{0}.exe" -f $Name)
                } | Where-Object { Test-Path $_ } | Select-Object -First 1
                if ($candidate) { return $candidate }
            }
        }
    }

    throw "$Name was not found. Install PostgreSQL client tools or add its bin folder to PATH."
}

function Protect-SecretFile([string]$Path) {
    if (-not (Test-IsWindows)) { throw 'Protect-SecretFile is only supported on Windows.' }
    & icacls.exe $Path /inheritance:r | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Failed to disable inherited permissions on $Path" }
    & icacls.exe $Path /grant:r '*S-1-5-18:(F)' '*S-1-5-32-544:(F)' | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Failed to restrict permissions on $Path" }
}

function Read-DbPassword([string]$InstallDir) {
    $path = Join-Path (Join-Path $InstallDir 'secrets') 'DB_PASSWORD'
    if (-not (Test-Path $path)) { throw "Database secret file not found: $path" }
    $value = [IO.File]::ReadAllText($path)
    if ([string]::IsNullOrWhiteSpace($value)) { throw 'Database secret file is empty.' }
    return $value
}

# Prefer the privately packaged runtime; never depend on a machine-wide JDK.
function Find-StoreJava([string]$InstallDir,[string]$BundleDir = '') {
    $paths = @()
    if ($InstallDir) { $paths += (Join-Path $InstallDir 'runtime\bin\java.exe') }
    if ($BundleDir) { $paths += (Join-Path $BundleDir 'runtime\bin\java.exe') }
    foreach ($path in $paths) {
        if (Test-Path -LiteralPath $path -PathType Leaf) { return (Resolve-Path -LiteralPath $path).Path }
    }
    throw 'Private Java runtime is missing. Use the complete Windows release ZIP.'
}
