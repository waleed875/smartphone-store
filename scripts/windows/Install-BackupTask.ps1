param(
    [string]$InstallDir = (Join-Path $env:ProgramData 'SmartphoneStore'),
    [string]$TaskName = 'SmartphoneStore-DailyBackup',
    [datetime]$DailyAt = ([datetime]::Today.AddHours(2))
)
. (Join-Path $PSScriptRoot 'Common.ps1')
Assert-Administrator
$backupScript = Join-Path $InstallDir 'scripts\Backup-Database.ps1'
if (-not (Test-Path $backupScript)) { throw "Installed backup script not found: $backupScript. Run Initialize-Production.ps1 first." }

$arg = "-NoProfile -NonInteractive -ExecutionPolicy Bypass -File `"$backupScript`" -InstallDir `"$InstallDir`""
$action = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument $arg
$trigger = New-ScheduledTaskTrigger -Daily -At $DailyAt.TimeOfDay
$principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Hours 2)
Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
Write-Host "Daily backup task installed: $TaskName at $($DailyAt.ToString('HH:mm'))"
