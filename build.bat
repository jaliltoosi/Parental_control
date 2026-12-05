@echo off
rem اسکریپت بیلد پروژه — JDK درست را برای Gradle تنظیم می‌کند
set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.4.101-hotspot"
cd /d "%~dp0"
call gradlew.bat %*
