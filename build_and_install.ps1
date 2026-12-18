$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$BuildDir = Join-Path $Root "build"
$GenDir = Join-Path $BuildDir "gen"
$ClassesDir = Join-Path $BuildDir "classes"
$DexDir = Join-Path $BuildDir "dex"

$SdkDir = "$env:LOCALAPPDATA\Android\Sdk"
$BuildTools = "$SdkDir\build-tools\36.0.0"
$AndroidJar = "$SdkDir\platforms\android-35\android.jar"
if (-not (Test-Path $AndroidJar)) {
    $AndroidJar = "$SdkDir\platforms\android-36\android.jar"
}
$Aapt2 = "$BuildTools\aapt2.exe"
$D8 = "$BuildTools\d8.bat"
$ZipAlign = "$BuildTools\zipalign.exe"
$ApkSigner = "$BuildTools\apksigner.bat"
$Adb = "$SdkDir\platform-tools\adb.exe"

$JavaHome = "C:\Program Files\Android\Android Studio\jbr"
$env:JAVA_HOME = $JavaHome
$Javac = "$JavaHome\bin\javac.exe"

$Clang = Get-ChildItem "$SdkDir\ndk" -Recurse -Filter "aarch64-linux-android35-clang.cmd" | Select-Object -First 1 -ExpandProperty FullName
$DebugKeystore = "$env:USERPROFILE\.android\debug.keystore"

if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
New-Item -ItemType Directory -Force $BuildDir, $GenDir, $ClassesDir, $DexDir | Out-Null

Write-Host "[1/6] Building native touchlockd daemon (ARM64)..." -ForegroundColor Cyan
$DaemonBin = Join-Path $BuildDir "touchlockd"
& $Clang -O2 -Wall -Wextra -o $DaemonBin (Join-Path $Root "daemon\touchlockd.c")
if ($LASTEXITCODE -ne 0) { throw "Failed to compile touchlockd" }

Write-Host "[2/6] Compiling Android resources (aapt2)..." -ForegroundColor Cyan
$ResZip = Join-Path $BuildDir "res.zip"
$UnsignedApk = Join-Path $BuildDir "app-unsigned.apk"
& $Aapt2 compile --dir (Join-Path $Root "app\res") -o $ResZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

& $Aapt2 link -I $AndroidJar `
    --manifest (Join-Path $Root "app\AndroidManifest.xml") `
    --java $GenDir `
    -o $UnsignedApk `
    $ResZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources and DEX..." -ForegroundColor Cyan
$JavaFiles = @(
    Get-ChildItem $GenDir -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName
    Get-ChildItem (Join-Path $Root "app\src") -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName
)
& $Javac --release 11 -encoding UTF-8 -cp $AndroidJar -d $ClassesDir @JavaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

$ClassFiles = Get-ChildItem $ClassesDir -Recurse -Filter "*.class" | Select-Object -ExpandProperty FullName
& $D8 --lib $AndroidJar --min-api 29 --output $DexDir @ClassFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[4/6] Packaging, aligning, and signing APK..." -ForegroundColor Cyan
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($UnsignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    $dexPath = Join-Path $DexDir "classes.dex"
    $existing = $zip.GetEntry("classes.dex")
    if ($existing) { $existing.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $dexPath, "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
} finally {
    $zip.Dispose()
}

$AlignedApk = Join-Path $BuildDir "app-aligned.apk"
$FinalApk = Join-Path $BuildDir "touch-lock.apk"
& $ZipAlign -f -p 4 $UnsignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

& $ApkSigner sign `
    --ks $DebugKeystore `
    --ks-pass pass:android `
    --key-pass pass:android `
    --ks-key-alias androiddebugkey `
    --out $FinalApk `
    $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Write-Host "[5/6] Pushing daemon and installing APK on tablet..." -ForegroundColor Cyan
& $Adb push $DaemonBin /data/local/tmp/touchlockd
& $Adb shell "chmod +x /data/local/tmp/touchlockd && pkill -x touchlockd 2>/dev/null || true"
& $Adb shell "/data/local/tmp/touchlockd --daemon"
& $Adb install -r $FinalApk
if ($LASTEXITCODE -ne 0) { throw "adb install failed" }

Write-Host "[6/6] Granting permissions and launching floating overlay..." -ForegroundColor Cyan
& $Adb shell "appops set com.blocco.touch SYSTEM_ALERT_WINDOW allow"
& $Adb shell "pm grant com.blocco.touch android.permission.POST_NOTIFICATIONS 2>/dev/null || true"
& $Adb shell "am start -n com.blocco.touch/.MainActivity --ez auto_show true"

Start-Sleep -Milliseconds 500
$status = & $Adb shell "printf 'STATUS\n' | toybox nc 127.0.0.1 27411"
Write-Host ""
Write-Host "Done! Service status: $status" -ForegroundColor Green
