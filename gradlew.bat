@echo off
setlocal

set "GRADLE_VERSION=8.14.3"
set "ROOT_DIR=%~dp0"
set "BOOTSTRAP_DIR=%ROOT_DIR%.gradle"
set "GRADLE_HOME=%BOOTSTRAP_DIR%\gradle-%GRADLE_VERSION%"
set "GRADLE_BIN=%GRADLE_HOME%\bin\gradle.bat"

if not exist "%GRADLE_BIN%" (
  if not exist "%BOOTSTRAP_DIR%" mkdir "%BOOTSTRAP_DIR%"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; $root=$env:BOOTSTRAP_DIR; $version=$env:GRADLE_VERSION; $zip=Join-Path $root ('gradle-' + $version + '-bin.zip'); $url='https://services.gradle.org/distributions/gradle-' + $version + '-bin.zip'; Invoke-WebRequest -Uri $url -OutFile $zip; Expand-Archive -Force -Path $zip -DestinationPath $root"
  if errorlevel 1 exit /b %ERRORLEVEL%
)

call "%GRADLE_BIN%" %*
