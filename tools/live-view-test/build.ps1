# Tests, builds and signs the APK using only the JDK and Android SDK packages in .toolchain.
# The two parts are independent, so they can run at the same time: -Part test and -Part apk.
param([ValidateSet('all', 'test', 'apk')][string]$Part = 'all')
$ErrorActionPreference = 'Stop'
$here  = $PSScriptRoot
$tools = Join-Path (Split-Path (Split-Path $here)) '.toolchain'
$jdk   = (Get-ChildItem "$tools\jdk" -Directory | Select-Object -First 1).FullName
$bt    = (Get-ChildItem "$tools\build-tools" -Directory | Select-Object -First 1).FullName
$jar   = (Get-ChildItem "$tools\platform" -Recurse -Filter android.jar | Select-Object -First 1).FullName
$key   = "$tools\test-signing.keystore"
$out   = "$here\build"

function Invoke-Tool([string]$exe, [string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path $exe -Leaf) failed with code $LASTEXITCODE" }
}

function New-CleanFolder([string]$path) {
    if (Test-Path $path) { Remove-Item -Recurse -Force $path }
    New-Item -ItemType Directory -Force $path | Out-Null
}

$src = (Get-ChildItem "$here\src" -Recurse -Filter *.java).FullName

if ($Part -ne 'apk') {
    New-CleanFolder "$out\test"
    $plain = @($src | Where-Object { $_ -match '\\(Ptp|LiveTest)\.java$' }) + (Get-ChildItem "$here\test" -Recurse -Filter *.java).FullName
    Invoke-Tool "$jdk\bin\javac.exe" (@('--release', '8', '-Xlint:-options', '-d', "$out\test") + $plain)
    Invoke-Tool "$jdk\bin\java.exe" @('-cp', "$out\test", 'com.canonmonitor.livetest.FakeCameraTest')
}
if ($Part -eq 'test') { return }

New-CleanFolder "$out\classes"
New-CleanFolder "$out\dex"
Invoke-Tool "$jdk\bin\javac.exe" (@('-source', '8', '-target', '8', '-Xlint:-options', '-bootclasspath', $jar, '-classpath', "$bt\core-lambda-stubs.jar", '-d', "$out\classes") + $src)
$classes = (Get-ChildItem "$out\classes" -Recurse -Filter *.class).FullName
Invoke-Tool "$jdk\bin\java.exe" (@('-cp', "$bt\lib\d8.jar", 'com.android.tools.r8.D8', '--release', '--min-api', '26', '--lib', $jar, '--output', "$out\dex") + $classes)
Invoke-Tool "$bt\aapt2.exe" @('compile', '--dir', "$here\res", '-o', "$out\res.zip")
Invoke-Tool "$bt\aapt2.exe" @('link', "$out\res.zip", '-I', $jar, '--manifest', "$here\AndroidManifest.xml", '-o', "$out\unsigned.apk")
Invoke-Tool "$jdk\bin\jar.exe" @('uf0', "$out\unsigned.apk", '-C', "$out\dex", 'classes.dex')
Invoke-Tool "$bt\zipalign.exe" @('-f', '4', "$out\unsigned.apk", "$out\aligned.apk")

# A throwaway key for test installs only. Never use it for a public release.
if (-not (Test-Path $key)) {
    Invoke-Tool "$jdk\bin\keytool.exe" @('-genkeypair', '-keystore', $key, '-storepass', 'testonly', '-alias', 'test', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=Local test build')
}
$apk = "$here\r6-live-view-test.apk"
Invoke-Tool "$jdk\bin\java.exe" @('-jar', "$bt\lib\apksigner.jar", 'sign', '--v4-signing-enabled', 'false', '--ks', $key, '--ks-pass', 'pass:testonly', '--out', $apk, "$out\aligned.apk")
Invoke-Tool "$jdk\bin\java.exe" @('-jar', "$bt\lib\apksigner.jar", 'verify', $apk)
Get-FileHash $apk -Algorithm SHA256 | Format-List
