@echo off
rem Starts build.sh inside Ubuntu on Windows. See README.md.
setlocal
set DISTRO=Ubuntu-24.04
wsl.exe -d %DISTRO% -- true >nul 2>&1
if errorlevel 1 (
  echo Ubuntu is not ready yet. Installing it now.
  echo When it asks, choose a name and a password. Type exit when it is done, then start this file again.
  echo If Windows asks for a restart, restart first.
  wsl.exe --install -d %DISTRO%
  pause
  exit /b 1
)
if not exist "%USERPROFILE%\.wslconfig" (
  (echo [wsl2]& echo memory=28GB& echo swap=32GB) > "%USERPROFILE%\.wslconfig"
  echo Giving Linux 28 GB of memory. This closes all open Linux windows.
  pause
  wsl.exe --shutdown
)
cd /d "%~dp0"
wsl.exe -d %DISTRO% -- bash ./build.sh
if errorlevel 1 (echo. & echo It stopped. The reason is above. Start this file again to go on.) else (echo. & echo The app is in the folder "out".)
pause
