@echo off
setlocal
if not exist out\NUL mkdir out
javac -encoding UTF-8 -d out src\main\java\zephyr\Zephyr.java
if errorlevel 1 exit /b 1
