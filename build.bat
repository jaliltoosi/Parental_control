@echo off
rem اسکریپت بیلد پروژه — JDK 17 را از مسیرهای رایج پیدا می‌کند و Gradle را اجرا می‌کند
if not defined JAVA_HOME if exist "C:\dev\jdk\jdk-17.0.21.1+2\bin\java.exe" set "JAVA_HOME=C:\dev\jdk\jdk-17.0.21.1+2"
if not defined JAVA_HOME if exist "C:\Program Files\Eclipse Adoptium\jdk-17.0.4.101-hotspot\bin\java.exe" set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.4.101-hotspot"
cd /d "%~dp0"
call gradlew.bat %*
