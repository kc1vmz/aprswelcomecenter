@echo off
echo Building APRS Welcome Center and Debian installer
call mvn -Pdeb clean verify
cd build_results
echo Gathering results
call gather.bat
cd ..
echo Done

