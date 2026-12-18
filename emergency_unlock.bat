@echo off
setlocal
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"

echo Forcing capacitive touchscreen unlock...
"%ADB%" shell "printf 'UNLOCK\n' | toybox nc 127.0.0.1 27411" 2>nul
"%ADB%" shell "pkill -x touchlockd 2>/dev/null || true"
"%ADB%" shell "/data/local/tmp/touchlockd --daemon" 2>nul
echo Finger touch restored.
timeout /t 2 >nul
