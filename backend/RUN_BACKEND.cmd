@echo off
cd /d "%~dp0"
echo Starting the Java backend on http://localhost:8080
echo Keep this window open.
call mvn spring-boot:run
if errorlevel 1 echo Backend startup failed. Read the error above.
