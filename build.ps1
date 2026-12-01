# FastOBD 构建脚本（PowerShell 版，等价 build.sh）
# aapt2 -> javac -> d8 -> 合并 dex -> zipalign -> apksigner
$ErrorActionPreference = 'Stop'

$SRC_DIR = $PSScriptRoot
$BUILD   = 'C:\obdbuild'
$APP_VER = '0.9.38'
$APP_CODE = 68

$SDK = 'C:\asdk'
$BT = Join-Path $SDK 'build-tools\36.1.0'
$ANDROID_JAR = Join-Path $SDK 'platforms\android-34\android.jar'
$AAPT2 = Join-Path $BT 'aapt2.exe'
$D8 = Join-Path $BT 'd8.bat'
$ZIPALIGN = Join-Path $BT 'zipalign.exe'
$APKSIGNER = Join-Path $BT 'apksigner.bat'

if (Test-Path $BUILD) { Remove-Item $BUILD -Recurse -Force }
foreach ($d in 'src','res','assets','compiled','out','classes','dex','gen') {
    New-Item -ItemType Directory -Path (Join-Path $BUILD $d) -Force | Out-Null
}

Copy-Item (Join-Path $SRC_DIR 'src\*') (Join-Path $BUILD 'src') -Recurse -Force
Copy-Item (Join-Path $SRC_DIR 'res\*') (Join-Path $BUILD 'res') -Recurse -Force
if (Test-Path (Join-Path $SRC_DIR 'assets')) {
    Copy-Item (Join-Path $SRC_DIR 'assets\*') (Join-Path $BUILD 'assets') -Recurse -Force
}
Copy-Item (Join-Path $SRC_DIR 'AndroidManifest.xml') $BUILD -Force

Write-Host '==> aapt2 compile'
& $AAPT2 compile --dir (Join-Path $BUILD 'res') -o (Join-Path $BUILD 'compiled')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '==> aapt2 link'
$linkArgs = @(
    'link',
    '-o', (Join-Path $BUILD 'out\base.apk'),
    '-I', $ANDROID_JAR,
    '--manifest', (Join-Path $BUILD 'AndroidManifest.xml'),
    '--min-sdk-version', '23',
    '--target-sdk-version', '34',
    '--version-code', "$APP_CODE",
    '--version-name', $APP_VER,
    '--java', (Join-Path $BUILD 'gen'),
    '--auto-add-overlay',
    '-A', (Join-Path $BUILD 'assets')
)
$linkArgs += (Get-ChildItem (Join-Path $BUILD 'compiled\*.flat') | ForEach-Object { $_.FullName })
& $AAPT2 @linkArgs
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '==> javac'
Push-Location $BUILD
Get-ChildItem -Path 'src','gen' -Recurse -Filter '*.java' | ForEach-Object { $_.FullName } |
    Set-Content -Encoding ASCII 'sources.txt'
& javac --release 8 -encoding UTF-8 -nowarn -cp $ANDROID_JAR -d classes '@sources.txt'
if ($LASTEXITCODE -ne 0) { Pop-Location; throw 'javac failed' }

Write-Host '==> d8'
Get-ChildItem 'classes' -Recurse -Filter '*.class' | ForEach-Object { $_.FullName } |
    Set-Content -Encoding ASCII 'classes.txt'
& $D8 --min-api 23 --lib $ANDROID_JAR --output dex '@classes.txt'
if ($LASTEXITCODE -ne 0) { Pop-Location; throw 'd8 failed' }
Pop-Location

Write-Host '==> package'
$mergeScript = @'
import sys, zipfile, os, shutil
b = sys.argv[1]
base = os.path.join(b, 'out', 'base.apk')
tmp = os.path.join(b, 'out', 'merged.apk')
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        store = item.filename in ('resources.arsc', 'AndroidManifest.xml') or item.filename.endswith('.dex')
        zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
        zi.compress_type = zipfile.ZIP_STORED if store else zipfile.ZIP_DEFLATED
        zout.writestr(zi, data)
    zout.write(os.path.join(b, 'dex', 'classes.dex'), 'classes.dex', zipfile.ZIP_DEFLATED)
shutil.move(tmp, base)
print('merged apk entries ok')
'@
$mergeScript | & python - $BUILD
if ($LASTEXITCODE -ne 0) { throw 'merge dex failed' }

Write-Host '==> zipalign'
& $ZIPALIGN -f -p 4 (Join-Path $BUILD 'out\base.apk') (Join-Path $BUILD 'out\aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

$KS = Join-Path $SRC_DIR 'debug.jks'
if (-not (Test-Path $KS)) {
    Write-Host '==> keystore'
    & keytool -genkeypair -keystore $KS -storepass android -keypass android `
        -alias obd -keyalg RSA -keysize 2048 -validity 10000 `
        -dname 'CN=OBD Link, O=OBD Link Dev, C=CN'
}

Write-Host '==> apksigner'
$APK = Join-Path $BUILD "out\FastOBD-$APP_VER.apk"
& $APKSIGNER sign --ks $KS --ks-pass pass:android --key-pass pass:android `
    --ks-key-alias obd --out $APK (Join-Path $BUILD 'out\aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

& $APKSIGNER verify --print-certs $APK | Select-Object -First 4
Get-Item $APK | Select-Object FullName,Length,LastWriteTime
Write-Host 'BUILD OK'
