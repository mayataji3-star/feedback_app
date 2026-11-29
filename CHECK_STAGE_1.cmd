@echo off
setlocal
cd /d "%~dp0"
echo Docker Desktop must be running. Tests create a separate disposable test database.
pushd backend
call mvn --batch-mode verify
if errorlevel 1 goto failed
popd
pushd frontend
call npm.cmd ci
if errorlevel 1 goto failed
call npm.cmd run build
if errorlevel 1 goto failed
popd
echo Stage 1 Java tests and Angular build passed.
pause
exit /b 0
:failed
popd
echo A check failed. Keep this window open and read the error above.
pause
exit /b 1
