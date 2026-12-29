$ErrorActionPreference = "Stop"

# Pure Java + aapt2/d8 build (no Gradle, zero external dependencies).
$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$DistDir = Join-Path $ProjectRoot "dist"
$ApkName = "PrismMusic_Android.apk"

# ASCII-only staging path so native SDK tools never see non-ASCII folder names
$StageRoot = [IO.Path]::GetFullPath((Join-Path $env:LOCALAPPDATA 'Temp\PrismMusic_Android_Build'))
if ((Split-Path $StageRoot -Leaf) -ne 'PrismMusic_Android_Build') { throw 'Unsafe staging path' }
if (Test-Path -LiteralPath $StageRoot) { Remove-Item -LiteralPath $StageRoot -Recurse -Force }
New-Item -ItemType Directory -Force -Path $StageRoot | Out-Null
Copy-Item -Recurse -Force (Join-Path $ProjectRoot "app") (Join-Path $StageRoot "app")
$AppDir = Join-Path $StageRoot "app\src\main"
$BuildDir = Join-Path $StageRoot "build"

# Locate SDK tools: $env:ANDROID_SDK, $env:ANDROID_HOME, or $env:PRISM_TOOLCHAIN / toolchain.path
$ToolchainBase = $env:PRISM_TOOLCHAIN
$ToolchainFile = Join-Path $ProjectRoot "toolchain.path"
if (-not $ToolchainBase -and (Test-Path -LiteralPath $ToolchainFile)) { $ToolchainBase = (Get-Content -LiteralPath $ToolchainFile -TotalCount 1).Trim() }
$SdkBase = if ($env:ANDROID_SDK) { $env:ANDROID_SDK } elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $null }

if ($SdkBase -and (Test-Path (Join-Path $SdkBase "build-tools\35.0.0\aapt2.exe"))) {
    $BuildTools = Join-Path $SdkBase "build-tools\35.0.0"
    $AndroidJar = Join-Path $SdkBase "platforms\android-35\android.jar"
} elseif ($ToolchainBase) {
    $BuildTools = Join-Path $ToolchainBase "build-tools-35.0.0\android-15"
    $AndroidJar = Join-Path $ToolchainBase "platforms-android-35\android-35\android.jar"
} else {
    throw "Set ANDROID_SDK (with build-tools/35.0.0 & platforms/android-35) or PRISM_TOOLCHAIN"
}

if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\javac.exe"))) {
    $JavaHome = $env:JAVA_HOME
} elseif ($ToolchainBase -and (Test-Path (Join-Path $ToolchainBase "jdk21\jdk-21.0.13+9\bin\javac.exe"))) {
    $JavaHome = Join-Path $ToolchainBase "jdk21\jdk-21.0.13+9"
} else {
    $JavacCmd = Get-Command javac.exe -ErrorAction SilentlyContinue
    if (-not $JavacCmd) { throw "JDK (javac.exe) not found; set JAVA_HOME or install JDK 17/21" }
    $JavaHome = Split-Path -Parent (Split-Path -Parent $JavacCmd.Source)
}

$env:JAVA_HOME = $JavaHome
$env:PATH = "$JavaHome\bin;$BuildTools;$env:PATH"
$Javac = Join-Path $JavaHome "bin\javac.exe"
$JarTool = Join-Path $JavaHome "bin\jar.exe"
$KeyTool = Join-Path $JavaHome "bin\keytool.exe"
$Aapt2 = Join-Path $BuildTools "aapt2.exe"
$D8 = Join-Path $BuildTools "d8.bat"
$ZipAlign = Join-Path $BuildTools "zipalign.exe"
$ApkSigner = Join-Path $BuildTools "apksigner.bat"

foreach ($d in @("compiled_res", "gen", "classes", "dex")) { New-Item -ItemType Directory -Force -Path "$BuildDir\$d" | Out-Null }
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null

Write-Host "[1/5] aapt2 compile + link"
$ResZip = Join-Path $BuildDir "compiled_res\res.zip"
& $Aapt2 compile --dir "$AppDir\res" -o $ResZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }
$UnsignedApk = Join-Path $BuildDir "unsigned.apk"
$LinkArgs = @("link", "-I", $AndroidJar, "--manifest", "$AppDir\AndroidManifest.xml", "--java", "$BuildDir\gen", "--auto-add-overlay", "-A", "$AppDir\assets")
if ($env:PRISM_PACKAGE) { $LinkArgs += @("--rename-manifest-package", $env:PRISM_PACKAGE) }
$LinkArgs += @("-o", $UnsignedApk, $ResZip)
& $Aapt2 @LinkArgs
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[2/5] javac"
# Optional build-time default Groq key (generated only inside temp staging dir; never committed to repo)
$SecretsDir = Join-Path $BuildDir "gen\com\oneuibook\prism"
New-Item -ItemType Directory -Force -Path $SecretsDir | Out-Null
$GroqKeyEsc = if ($env:PRISM_GROQ_KEY) { $env:PRISM_GROQ_KEY.Trim().Replace('\', '\\').Replace('"', '\"') } else { "" }
$SecretsJava = "package com.oneuibook.prism;`nfinal class BuildSecrets { static final String DEFAULT_GROQ_KEY = `"$GroqKeyEsc`"; }`n"
[System.IO.File]::WriteAllText((Join-Path $SecretsDir "BuildSecrets.java"), $SecretsJava, (New-Object System.Text.UTF8Encoding($false)))

$JavaFiles = @()
$JavaFiles += Get-ChildItem -Recurse -Filter "*.java" "$AppDir\java" | Select-Object -ExpandProperty FullName
$JavaFiles += Get-ChildItem -Recurse -Filter "*.java" "$BuildDir\gen" | Select-Object -ExpandProperty FullName
$SourceListFile = Join-Path $BuildDir "sources.txt"
[System.IO.File]::WriteAllLines($SourceListFile, $JavaFiles, (New-Object System.Text.UTF8Encoding($false)))
& $Javac --release 11 -encoding UTF-8 -Xlint:-options -nowarn -cp $AndroidJar -d "$BuildDir\classes" "@$SourceListFile"
if ($LASTEXITCODE -ne 0) { throw "javac compilation failed" }

Write-Host "[3/5] d8"
$ClassesJar = Join-Path $BuildDir "classes.jar"
& $JarTool cf $ClassesJar -C "$BuildDir\classes" .
if ($LASTEXITCODE -ne 0) { throw "jar creation failed" }
& $D8 --release --min-api 31 --lib $AndroidJar --output "$BuildDir\dex" $ClassesJar
if ($LASTEXITCODE -ne 0) { throw "d8 dexing failed" }

Write-Host "[4/5] package + zipalign"
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$Zip = [System.IO.Compression.ZipFile]::Open($UnsignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    Get-ChildItem -Filter "*.dex" "$BuildDir\dex" | ForEach-Object {
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($Zip, $_.FullName, $_.Name, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally { $Zip.Dispose() }
$AlignedApk = Join-Path $BuildDir "aligned.apk"
& $ZipAlign -f -P 16 4 $UnsignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[5/5] sign"
$KeyAlias = if ($env:PRISM_KEY_ALIAS) { $env:PRISM_KEY_ALIAS } else { "prism" }
$KeyPass = if ($env:PRISM_KEY_PASS) { $env:PRISM_KEY_PASS } else { "android" }
$StorePass = if ($env:PRISM_STORE_PASS) { $env:PRISM_STORE_PASS } else { "android" }
if ($env:PRISM_KEYSTORE) {
    if (-not (Test-Path -LiteralPath $env:PRISM_KEYSTORE)) { throw "Keystore not found: $($env:PRISM_KEYSTORE)" }
    # Reference external keystore directly without ever copying it into the repository
    $Keystore = $env:PRISM_KEYSTORE
} else {
    $PersistKeystore = Join-Path $ProjectRoot "keystore.jks"
    if (-not (Test-Path -LiteralPath $PersistKeystore)) {
        & $KeyTool -genkeypair -keystore $PersistKeystore -alias $KeyAlias -keyalg RSA -keysize 2048 -validity 10000 `
            -storepass $StorePass -keypass $KeyPass -dname "CN=Prism Music Mod"
        if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
    }
    $Keystore = $PersistKeystore
}

$SignedApk = Join-Path $BuildDir "signed.apk"
& $ApkSigner sign --ks $Keystore --ks-key-alias $KeyAlias --ks-pass "pass:$StorePass" --key-pass "pass:$KeyPass" --out $SignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }
& $ApkSigner verify $SignedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

$ManifestText = Get-Content -LiteralPath "$AppDir\AndroidManifest.xml" -Raw
if ($ManifestText -notmatch 'android:versionCode="(\d+)"') { throw "versionCode missing" }
$Code = $Matches[1]
if ($ManifestText -notmatch "android:versionName=`"v$Code`"") { throw "versionName must be v$Code" }
$MainText = Get-Content -LiteralPath "$AppDir\java\com\oneuibook\prism\MainActivity.java" -Raw
if ($MainText -notmatch "VERSION\s*=\s*`"v$Code`"") { throw "MainActivity.VERSION must be v$Code" }

$FinalApk = Join-Path $DistDir $ApkName
$VersionedApk = Join-Path $DistDir "NowAndThen-v$Code.apk"
Copy-Item $SignedApk $FinalApk -Force
Copy-Item $SignedApk $VersionedApk -Force
$SizeMB = [Math]::Round((Get-Item $VersionedApk).Length / 1MB, 2)
Write-Host "BUILD SUCCESSFUL: $VersionedApk ($SizeMB MB)"
