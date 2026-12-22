param(
  [string]$ProjectRoot = $PSScriptRoot
)

$ErrorActionPreference = "Stop"

$SdkRoot = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$BuildTools = Join-Path $SdkRoot "build-tools\36.0.0"
$AndroidJar = Join-Path $SdkRoot "platforms\android-35\android.jar"
$JbrBin = "C:\Program Files\Android\Android Studio\jbr\bin"

$Aapt2 = Join-Path $BuildTools "aapt2.exe"
$D8 = Join-Path $BuildTools "d8.bat"
$ZipAlign = Join-Path $BuildTools "zipalign.exe"
$ApkSigner = Join-Path $BuildTools "apksigner.bat"
$Javac = Join-Path $JbrBin "javac.exe"
$JarExe = Join-Path $JbrBin "jar.exe"
$Keytool = Join-Path $JbrBin "keytool.exe"

$BuildDir = Join-Path $ProjectRoot "build_apk"
$GenDir = Join-Path $BuildDir "gen"
$ClassesDir = Join-Path $BuildDir "classes"
$DexDir = Join-Path $BuildDir "dex"
$OutDir = Join-Path $ProjectRoot "dist"

Remove-Item -Recurse -Force $BuildDir -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $GenDir, $ClassesDir, $DexDir, $OutDir | Out-Null

$AppMain = Join-Path $ProjectRoot "app\src\main"
$ResDir = Join-Path $AppMain "res"
$Manifest = Join-Path $AppMain "AndroidManifest.xml"
$JavaSrcDir = Join-Path $AppMain "java"

Write-Host "[1/6] Compiling resources with aapt2..."
$ResZip = Join-Path $BuildDir "res.zip"
& $Aapt2 compile --dir $ResDir -o $ResZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/6] Linking resources with aapt2..."
$UnalignedApk = Join-Path $BuildDir "app-unaligned.apk"
& $Aapt2 link $ResZip `
  -I $AndroidJar `
  --manifest $Manifest `
  --java $GenDir `
  --min-sdk-version 26 `
  --target-sdk-version 35 `
  -o $UnalignedApk
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Native Java sources..."
$JavaFiles = @()
$JavaFiles += (Get-ChildItem -Path $JavaSrcDir -Recurse -Filter "*.java" | ForEach-Object { $_.FullName })
$JavaFiles += (Get-ChildItem -Path $GenDir -Recurse -Filter "*.java" | ForEach-Object { $_.FullName })
& $Javac --release 11 -encoding UTF-8 -cp $AndroidJar -d $ClassesDir $JavaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Converting bytecode to DEX with d8..."
$ClassesJar = Join-Path $BuildDir "classes.jar"
& $JarExe cf $ClassesJar -C $ClassesDir .
if ($LASTEXITCODE -ne 0) { throw "jar failed" }
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
& $D8 --min-api 26 --lib $AndroidJar --output $DexDir $ClassesJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Packaging classes.dex into APK & zipaligning..."
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$DexFile = Join-Path $DexDir "classes.dex"
$ZipArchive = [System.IO.Compression.ZipFile]::Open($UnalignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
try {
  $existing = $ZipArchive.GetEntry("classes.dex")
  if ($existing -ne $null) { $existing.Delete() }
  [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($ZipArchive, $DexFile, "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
} finally {
  $ZipArchive.Dispose()
}

$AlignedApk = Join-Path $BuildDir "app-aligned.apk"
& $ZipAlign -f -p 4 $UnalignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Signing APK with apksigner..."
$Keystore = Join-Path $ProjectRoot "chadian-release.keystore"
if (!(Test-Path $Keystore)) {
  & $Keytool -genkeypair -v -keystore $Keystore -storepass chadian123 -keypass chadian123 -alias chadian -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=ChaDianWangLe, OU=App, O=ChaDian, L=Beijing, S=Beijing, C=CN"
  if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$SignedApk = Join-Path $OutDir "chadianwangle-v5.0.1-native-signed.apk"
& $ApkSigner sign --ks $Keystore --ks-pass pass:chadian123 --key-pass pass:chadian123 --ks-key-alias chadian --out $SignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

& $ApkSigner verify --verbose $SignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Write-Host "NATIVE APK BUILD SUCCESSFUL: $SignedApk"
