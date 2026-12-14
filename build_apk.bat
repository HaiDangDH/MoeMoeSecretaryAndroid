@echo off
rem Build APK phát hành. Cần: JDK 17+, Android SDK (Android Studio đã có), keystore.properties (tuỳ chọn, xem README).
setlocal
cd /d "%~dp0"
if not exist gradlew.bat (
  echo Chua co gradlew.bat. Chay mot lan: gradle wrapper --gradle-version 8.10.2
  exit /b 1
)
call gradlew.bat :core:test :data:testDebugUnitTest :overlay:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease
if errorlevel 1 exit /b %errorlevel%
if not exist dist mkdir dist
copy /Y app\build\outputs\apk\release\*.apk dist\ >nul
echo.
echo Xong. APK nam trong thu muc dist\
endlocal
