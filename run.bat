@echo off
setlocal
cd /d "%~dp0"
where java >nul 2>&1
if errorlevel 1 (
  echo Java 17 or 21 is required. Install a JDK and reopen this file.
  pause
  exit /b 1
)
if exist "target\invictus-fit.jar" (
  java -jar "target\invictus-fit.jar"
) else if exist "dist\invictus-fit.jar" (
  java -jar "dist\invictus-fit.jar"
) else (
  call mvnw.cmd clean package
  if errorlevel 1 (
    pause
    exit /b 1
  )
  java -jar "target\invictus-fit.jar"
)
if errorlevel 1 pause
