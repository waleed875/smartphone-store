param(
    [Parameter(Mandatory=$true)][string]$JarPath,
    [Parameter(Mandatory=$true)][string]$DesktopInstaller,
    [Parameter(Mandatory=$true)][string]$WinSwPath,
    [Parameter(Mandatory=$true)][string]$RuntimeDir,
    [string]$Version = '1.2.1',
    [bool]$Signed = $false,
    [string]$OutputDir = (Join-Path (Get-Location) 'release-bundle')
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$jar = (Resolve-Path $JarPath).Path
$installer = (Resolve-Path $DesktopInstaller).Path
$winsw = (Resolve-Path $WinSwPath).Path
$runtime = (Resolve-Path $RuntimeDir).Path
if (-not (Test-Path (Join-Path $runtime 'bin\java.exe'))) { throw 'Offline Java runtime is missing bin/java.exe' }
$runtimeVersion = (& (Join-Path $runtime 'bin\java.exe') --version | Select-Object -First 1) -join ''
if ($LASTEXITCODE -ne 0 -or $runtimeVersion -notmatch '^(?:openjdk|java)\s+21(?:\.|\s|$)') { throw "Expected a Java 21 runtime, got $runtimeVersion" }
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path

if (Test-Path $OutputDir) { Remove-Item $OutputDir -Recurse -Force }
$serverDir = Join-Path $OutputDir 'server'
$toolsDir = Join-Path $OutputDir 'tools'
$scriptsDir = Join-Path $OutputDir 'scripts'
$docsDir = Join-Path $OutputDir 'docs'
$desktopDir = Join-Path $OutputDir 'desktop'
$runtimeDir = Join-Path $OutputDir 'runtime'
New-Item -ItemType Directory -Force -Path $serverDir,$toolsDir,$scriptsDir,$docsDir,$desktopDir | Out-Null

Copy-Item $jar (Join-Path $serverDir 'app.jar')
Copy-Item $installer (Join-Path $desktopDir (Split-Path $installer -Leaf))
Copy-Item $winsw (Join-Path $toolsDir 'WinSW-x64.exe')
Copy-Item $runtime $runtimeDir -Recurse -Force
Get-ChildItem (Join-Path $root 'scripts\windows') -Filter '*.ps1' -File | Where-Object { $_.Name -notmatch 'Tailscale' } | Copy-Item -Destination $scriptsDir
Copy-Item (Join-Path $root 'INSTALL-LOCAL.cmd') (Join-Path $OutputDir 'INSTALL-LOCAL.cmd')
Copy-Item (Join-Path $root 'docs\WINDOWS_PRODUCTION.md') $docsDir
Copy-Item (Join-Path $root 'docs\CLIENT_INSTALL_TODAY.md') $docsDir
Copy-Item (Join-Path $root 'docs\SECURITY_RELEASE_GATE.md') $docsDir
Copy-Item (Join-Path $root 'docs\MIGRATE_POSTGRES_LOCAL.md') $docsDir
Copy-Item (Join-Path $root 'docs\FINANCIAL_RECONCILIATION.md') $docsDir

$manifest = [ordered]@{
    product = 'Smartphone Store'
    version = $Version
    architecture = 'x64'
    createdAtUtc = [DateTime]::UtcNow.ToString('o')
    backend = 'server/app.jar'
    desktopInstaller = 'desktop/' + (Split-Path $installer -Leaf)
    serviceWrapper = 'tools/WinSW-x64.exe'
    runtime = 'runtime/bin/java.exe'
    prerequisites = @('Windows 10/11 x64','Private Java 21 runtime included','PostgreSQL 18 local instance with client tools')
    signed = $Signed
}
$manifest | ConvertTo-Json -Depth 4 | Set-Content -Encoding UTF8 (Join-Path $OutputDir 'release-manifest.json')

$outputRoot = (Resolve-Path $OutputDir).Path
$hashLines = Get-ChildItem $OutputDir -Recurse -File | Where-Object Name -ne 'SHA256SUMS.txt' | Sort-Object FullName | ForEach-Object {
    $hash = (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $relative = $_.FullName.Substring($outputRoot.Length)
    if ($relative.StartsWith('\')) { $relative = $relative.Substring(1) }
    $relative = $relative.Replace('\','/')
    "$hash  $relative"
}
$hashLines | Set-Content -Encoding ascii (Join-Path $OutputDir 'SHA256SUMS.txt')
Write-Host "Release bundle staged: $OutputDir (installer signed: $Signed)"
