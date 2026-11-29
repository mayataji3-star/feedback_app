@echo off
cd /d "%~dp0"
echo Cafe Feedback Board
echo Close your old Java and Angular terminals before starting.
echo Docker Desktop must be open. This starts the database and opens two code terminals.
echo.
where docker >nul 2>nul
if errorlevel 1 goto docker_missing
where java >nul 2>nul
if errorlevel 1 goto java_missing
where mvn >nul 2>nul
if errorlevel 1 goto maven_missing
where npm >nul 2>nul
if errorlevel 1 goto node_missing
docker info >nul 2>nul
if errorlevel 1 goto docker_stopped
docker compose up -d --wait database
if errorlevel 1 goto failed
start "Feedback backend" cmd /k call "%~dp0backend\RUN_BACKEND.cmd"
start "Feedback frontend" cmd /k call "%~dp0frontend\RUN_FRONTEND.cmd"
echo.
echo Keep both new terminals open. Wait for the Java Started message and Angular Local URL.
echo Then open http://localhost:4200 in your browser.
echo The first run downloads libraries and may take several minutes.
pause
exit /b 0
:docker_missing
echo Docker command was not found. Install Docker Desktop and reopen this file.
goto failed
:java_missing
echo Java was not found. Install Java JDK 21 and reopen this file.
goto failed
:maven_missing
echo Maven was not found. Add Maven bin to your PATH and reopen this file.
goto failed
:node_missing
echo Node and npm were not found. Install a supported Node version and reopen this file.
goto failed
:docker_stopped
echo Docker engine is not responding. Open Docker Desktop and wait for Engine running.
:failed
echo Startup did not complete. Read the error above.
pause
exit /b 1
