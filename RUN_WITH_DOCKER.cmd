@echo off
cd /d "%~dp0"
echo Docker Desktop must be open.
echo Close any existing Angular terminal using port 4200 before starting.
echo This builds the three services inside Docker. The first build may take several minutes.
docker compose up --build -d
if errorlevel 1 goto failed
echo.
echo Open http://localhost:4200 after the backend has started.
echo If the page says it cannot load feedback, wait briefly and click Refresh.
start "" "http://localhost:4200"
pause
exit /b 0
:failed
echo Startup did not complete. Read the error above.
pause
exit /b 1
