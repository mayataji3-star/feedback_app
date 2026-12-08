@echo off
cd /d "%~dp0"
if not exist "node_modules\.bin\ng.cmd" goto install
call npm.cmd ls --depth=0 >nul 2>nul
if errorlevel 1 goto install
goto serve
:install
echo Installing or repairing Angular libraries. This may take several minutes.
call npm.cmd install --no-audit --no-fund
if errorlevel 1 goto failed
if not exist "node_modules\.bin\ng.cmd" goto incomplete
:serve
echo Opening the Angular development server on http://localhost:4200
call npm.cmd start
if errorlevel 1 goto failed
exit /b 0
:incomplete
echo Angular installation is incomplete. The ng command was not created.
goto failed
:failed
echo Frontend startup failed. Keep this window open and read the error above.
exit /b 1
