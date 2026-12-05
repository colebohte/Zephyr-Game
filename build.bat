@echo off
setlocal
if not exist out\NUL mkdir out
set "JAVAC="
where javac >nul 2>nul
if not errorlevel 1 set "JAVAC=javac"
if not defined JAVAC if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" set "JAVAC=%JAVA_HOME%\bin\javac.exe"
if not defined JAVAC for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk-*") do if exist "%%~fD\bin\javac.exe" set "JAVAC=%%~fD\bin\javac.exe"
if not defined JAVAC for /d %%D in ("%ProgramFiles%\Java\jdk-*") do if exist "%%~fD\bin\javac.exe" set "JAVAC=%%~fD\bin\javac.exe"
if not defined JAVAC (
  echo Java compiler javac was not found. Install a JDK 17 or newer, add its bin folder to PATH, or set JAVA_HOME.
  exit /b 1
)
"%JAVAC%" -encoding UTF-8 -sourcepath src\main\java -d out src\main\java\zephyr\Zephyr.java
if errorlevel 1 exit /b 1
