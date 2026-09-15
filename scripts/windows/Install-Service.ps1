param(
    [Parameter(Mandatory=$true)][string]$WinSwPath,
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore'),
    [string]$ServiceId = 'SmartphoneStoreBackend'
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator

$winsw = (Resolve-Path $WinSwPath).Path
$java = (Get-Command java -ErrorAction Stop).Source
$appJar = Join-Path $InstallDir 'app.jar'
$secretFile = Join-Path $InstallDir 'secrets\DB_PASSWORD'
if (-not (Test-Path $appJar)) { throw "Application JAR not found: $appJar. Run Initialize-Production.ps1 first." }
if (-not (Test-Path $secretFile)) { throw "Database secret not found: $secretFile. Run Initialize-Production.ps1 first." }

$serviceExe = Join-Path $InstallDir 'SmartphoneStoreService.exe'
$serviceXml = Join-Path $InstallDir 'SmartphoneStoreService.xml'
$logsDir = Join-Path $InstallDir 'logs'
New-Item -ItemType Directory -Force -Path $logsDir | Out-Null
Copy-Item $winsw $serviceExe -Force

function XmlEscape([string]$Value) { return [Security.SecurityElement]::Escape($Value) }
$secretDirUri = ((Join-Path $InstallDir 'secrets').Replace('\','/')) + '/'
$xml = @"
<service>
  <id>$(XmlEscape $ServiceId)</id>
  <name>Smartphone Store Backend</name>
  <description>Local backend service for Smartphone Store ERP.</description>
  <executable>$(XmlEscape $java)</executable>
  <arguments>-jar &quot;$(XmlEscape $appJar)&quot; --spring.profiles.active=prod --spring.config.import=configtree:$(XmlEscape $secretDirUri)</arguments>
  <workingdirectory>$(XmlEscape $InstallDir)</workingdirectory>
  <logpath>$(XmlEscape $logsDir)</logpath>
  <log mode="roll-by-size-time">
    <sizeThreshold>10485760</sizeThreshold>
    <pattern>yyyyMMdd</pattern>
    <autoRollAtTime>00:00:00</autoRollAtTime>
    <zipOlderThanNumDays>14</zipOlderThanNumDays>
  </log>
  <onfailure action="restart" delay="10 sec"/>
  <resetfailure>1 hour</resetfailure>
  <stoptimeout>20 sec</stoptimeout>
  <startmode>Automatic</startmode>
</service>
"@
[IO.File]::WriteAllText($serviceXml,$xml,(New-Object Text.UTF8Encoding($false)))

$existing = Get-Service -Name $ServiceId -ErrorAction SilentlyContinue
if ($existing) { throw "Service $ServiceId already exists. Uninstall it explicitly before reinstalling." }

Push-Location $InstallDir
try {
    & $serviceExe install
    if ($LASTEXITCODE -ne 0) { throw 'WinSW service installation failed.' }
    & $serviceExe start
    if ($LASTEXITCODE -ne 0) { throw 'WinSW service start failed.' }
} finally { Pop-Location }

$service = Get-Service -Name $ServiceId -ErrorAction Stop
Write-Host "Service installed: $($service.Name) / $($service.Status)"
Write-Host 'Backend remains bound to 127.0.0.1 in the production profile; PostgreSQL is not exposed by this script.'
