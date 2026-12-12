@echo off
REM Builds StoryLoom APK with Android Studio's bundled tools. Needs Android Studio installed.
cd /d "%~dp0"
if not defined JAVA_HOME set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
call gradlew.bat :app:assembleRelease
if errorlevel 1 (echo BUILD FAILED & pause & exit /b 1)
copy /Y "app\build\outputs\apk\release\app-release.apk" "StoryLoom-v1.0.0.apk"
echo.
echo APK ready: %~dp0StoryLoom-v1.0.0.apk
pause
