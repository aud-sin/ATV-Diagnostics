param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Java = $env:JAVA_HOME,
    [string]$KeyStore = "$env:USERPROFILE\.android\atv-diagnostics-release\release.p12",
    [string]$KeyAlias = 'atv-diagnostics-release',
    [string]$PasswordFile
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = $env:ANDROID_SDK_ROOT }
if (!$Sdk) { throw 'Set ANDROID_HOME or pass -Sdk.' }
if (!$Java) { throw 'Set JAVA_HOME or pass -Java.' }
if (!(Test-Path -LiteralPath $KeyStore)) { throw 'Release keystore is missing. Pass -KeyStore and -KeyAlias to use your own signing key.' }
$defaultStore = Join-Path $env:USERPROFILE '.android\atv-diagnostics-release\release.p12'
if (!$PasswordFile -and (Resolve-Path -LiteralPath $KeyStore).Path -eq $defaultStore) {
    $localPasswordFile = Join-Path (Split-Path $defaultStore -Parent) 'release-password.clixml'
    if (Test-Path -LiteralPath $localPasswordFile) { $PasswordFile = $localPasswordFile }
}
[xml]$manifest = Get-Content (Join-Path $PSScriptRoot 'AndroidManifest.xml')
$version = $manifest.manifest.GetAttribute('versionName', 'http://schemas.android.com/apk/res/android')
if (!$version) { throw 'Missing Android versionName.' }
$minApi = $manifest.manifest.'uses-sdk'.GetAttribute('minSdkVersion', 'http://schemas.android.com/apk/res/android')
if ($minApi -notmatch '^\d+$') { throw 'Missing or invalid Android minSdkVersion.' }
$platform = Join-Path $Sdk 'platforms/android-36/android.jar'
$tools = Join-Path $Sdk 'build-tools/36.1.0'
$build = Join-Path $PSScriptRoot 'build'
$out = Join-Path $build "v$version"
$classes = Join-Path $out 'classes'
$dex = Join-Path $out 'dex'
$generated = Join-Path $out 'generated'
New-Item -ItemType Directory -Force $out,$classes,$dex,$generated | Out-Null
function Invoke-Tool($program, [string[]]$arguments) {
    & $program @arguments
    if ($LASTEXITCODE -ne 0) { throw "$program failed ($LASTEXITCODE)" }
}
$res = Join-Path $out 'resources.zip'
Invoke-Tool (Join-Path $tools 'aapt2.exe') @('compile','--dir',(Join-Path $PSScriptRoot 'res'),'-o',$res)
$unsigned = Join-Path $out 'unsigned.apk'
Invoke-Tool (Join-Path $tools 'aapt2.exe') @('link','-I',$platform,'--manifest',(Join-Path $PSScriptRoot 'AndroidManifest.xml'),'--java',$generated,'-o',$unsigned,$res)
$sources = @(Get-ChildItem (Join-Path $PSScriptRoot 'src'),$generated -Recurse -Filter '*.java' | ForEach-Object FullName)
Invoke-Tool (Join-Path $Java 'bin/javac.exe') (@('--release','8','-encoding','UTF-8','-classpath',$platform,'-d',$classes) + $sources)
$classFiles = @(Get-ChildItem $classes -Recurse -Filter '*.class' | ForEach-Object FullName)
$env:JAVA_HOME = $Java
Invoke-Tool (Join-Path $tools 'd8.bat') (@('--min-api',$minApi,'--lib',$platform,'--output',$dex) + $classFiles)
# jar normalizes nested asset paths to forward slashes on Windows so
# AssetManager.open("licenses/...") can read the bundled notices.
Invoke-Tool (Join-Path $Java 'bin/jar.exe') @('uf',$unsigned,'-C',$dex,'classes.dex','-C',$PSScriptRoot,'assets')
$aligned = Join-Path $out 'aligned.apk'
Invoke-Tool (Join-Path $tools 'zipalign.exe') @('-f','4',$unsigned,$aligned)
$apk = Join-Path $build "atv-diagnostics-$version.apk"
$passwordEnvironment = 'ATV_DIAGNOSTICS_SIGNING_PASSWORD'
$temporaryPassword = [string]::IsNullOrEmpty([Environment]::GetEnvironmentVariable($passwordEnvironment, 'Process'))
try {
    if ($temporaryPassword) {
        $password = if ($PasswordFile) { Import-Clixml -LiteralPath $PasswordFile } else { Read-Host 'Signing keystore password' -AsSecureString }
        if ($password -isnot [System.Security.SecureString]) { throw 'Signing password must be a SecureString.' }
        $passwordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($password)
        try {
            [Environment]::SetEnvironmentVariable($passwordEnvironment, [Runtime.InteropServices.Marshal]::PtrToStringBSTR($passwordPointer), 'Process')
        } finally {
            [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($passwordPointer)
        }
    }
    Invoke-Tool (Join-Path $tools 'apksigner.bat') @('sign','--ks',$KeyStore,'--ks-key-alias',$KeyAlias,'--ks-pass',"env:$passwordEnvironment",'--key-pass',"env:$passwordEnvironment",'--out',$apk,$aligned)
} finally {
    if ($temporaryPassword) { [Environment]::SetEnvironmentVariable($passwordEnvironment, $null, 'Process') }
}
Invoke-Tool (Join-Path $tools 'apksigner.bat') @('verify','--verbose',$apk)
Write-Host $apk
