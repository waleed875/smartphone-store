# Bundle a private Java 21 runtime so store PCs do not need a global JDK/JRE.
# Executed on the build machine (Windows JDK 21), never on the client's PC.
[CmdletBinding()]
param([Parameter(Mandatory=$true)][string]$OutputDir)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$jdkBin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } else { '' }
$jlink = if ($jdkBin -and (Test-Path (Join-Path $jdkBin 'jlink.exe'))) {
    Join-Path $jdkBin 'jlink.exe'
} else {
    (Get-Command jlink.exe -ErrorAction Stop).Source
}
$java = if ($jdkBin -and (Test-Path (Join-Path $jdkBin 'java.exe'))) {
    Join-Path $jdkBin 'java.exe'
} else {
    (Get-Command java.exe -ErrorAction Stop).Source
}
$jdkVersion = (& $java --version | Select-Object -First 1) -join ''
if ($LASTEXITCODE -ne 0 -or $jdkVersion -notmatch '^(?:openjdk|java)\s+21(?:\.|\s|$)') {
    throw "Building the runtime requires a Windows JDK 21, found: $jdkVersion"
}

$output = [IO.Path]::GetFullPath($OutputDir)
if (Test-Path -LiteralPath $output) { Remove-Item -LiteralPath $output -Recurse -Force }
$parent = Split-Path $output -Parent
New-Item -Path $parent -ItemType Directory -Force | Out-Null
# A full standard Java 21 module set avoids missing modules loaded dynamically by
# JDBC, security, reflection and desktop printing. Reduce it only after system tests.
& $jlink --add-modules ALL-MODULE-PATH --strip-debug --no-man-pages --no-header-files --output $output
if ($LASTEXITCODE -ne 0) { throw "jlink failed building runtime: $output" }
$bundledJava = Join-Path $output 'bin\java.exe'
if (-not (Test-Path -LiteralPath $bundledJava)) { throw 'jlink did not create bin/java.exe.' }
$bundledVersion = (& $bundledJava --version | Select-Object -First 1) -join ''
if ($LASTEXITCODE -ne 0 -or $bundledVersion -notmatch '^(?:openjdk|java)\s+21(?:\.|\s|$)') {
    throw "Bundled runtime version invalid: $bundledVersion"
}
Write-Host "Offline Java runtime ready: $bundledVersion at $output"
