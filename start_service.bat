@echo off
setlocal
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "BIN=%~dp0build\touchlockd"

echo Waiting for Wacom MovinkPad 11 over USB...
"%ADB%" wait-for-device

if exist "%BIN%" (
    "%ADB%" shell "test -x /data/local/tmp/touchlockd" 2>nul || (
        echo Pushing touchlockd to tablet...
        "%ADB%" push "%BIN%" /data/local/tmp/touchlockd >nul
        "%ADB%" shell "chmod +x /data/local/tmp/touchlockd"
    )
)

"%ADB%" shell "settings put global adb_allowed_connection_time 0" 2>nul
"%ADB%" shell "pkill -x touchlockd 2>/dev/null || true"
"%ADB%" shell "/data/local/tmp/touchlockd --daemon"
"%ADB%" shell "appops set com.blocco.touch SYSTEM_ALERT_WINDOW allow" 2>nul
"%ADB%" shell "am start -n com.blocco.touch/.MainActivity --ez auto_show true" >nul

echo.
echo Touch Lock service is running. You can safely unplug the USB cable now.
for /f "delims=" %%S in ('"%ADB%" shell "printf 'STATUS\n' | toybox nc 127.0.0.1 27411"') do echo Status: %%S
echo.
timeout /t 3 >nul
