@echo off
cd /d "%~dp0"
echo Starting Blacklight: Ascension 1.21.1 Playtest Client...
call .\gradlew.bat runClient --no-daemon
pause
