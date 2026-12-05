@echo off
setlocal
call build.bat
if errorlevel 1 exit /b 1
set "JAVA="
where java >nul 2>nul
if not errorlevel 1 set "JAVA=java"
if not defined JAVA if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"
if not defined JAVA for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk-*") do if exist "%%~fD\bin\java.exe" set "JAVA=%%~fD\bin\java.exe"
if not defined JAVA for /d %%D in ("%ProgramFiles%\Java\jdk-*") do if exist "%%~fD\bin\java.exe" set "JAVA=%%~fD\bin\java.exe"
if not defined JAVA (
  echo Java runtime java was not found. Install a JDK 17 or newer, add its bin folder to PATH, or set JAVA_HOME.
  exit /b 1
)
"%JAVA%" -cp out zephyr.Zephyr %*
