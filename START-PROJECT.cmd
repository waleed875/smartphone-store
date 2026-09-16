@echo off
setlocal
cd /d "%~dp0"

if /I "%~1"=="stop" (
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\dev\Start-Project.ps1" -Stop
  goto :eof
)

if /I "%~1"=="web" (
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\dev\Start-Project.ps1" -NoDesktop
  goto :eof
)

powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\dev\Start-Project.ps1"
