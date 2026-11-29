@echo off
cd /d "%~dp0"
echo Installing the Angular libraries. This may take several minutes.
call npm.cmd ci
if errorlevel 1 goto failed
echo Opening the Angular development server on http://localhost:4200
call npm.cmd start
if errorlevel 1 goto failed
exit /b 0
:failed
echo Frontend startup failed. Read the error above.
