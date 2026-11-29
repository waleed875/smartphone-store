@echo off
setlocal
title Smartphone Store - Local Installation
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\Install-Local.ps1"
if errorlevel 1 (
  echo.
  echo Installation did not finish. Read the error above.
  echo Right-click INSTALL-LOCAL.cmd and choose "Run as administrator".
)
echo.
pause
