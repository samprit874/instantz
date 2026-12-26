param(
    [string]$PlatformJar = "",
    [string]$BuildTools = ""
)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

$SdkCandidates = @(
    $env:ANDROID_HOME,
    $env:ANDROID_SDK_ROOT,
    "D:\testing\FRIDAY\android-sdk",
    "$env:LOCALAPPDATA\Android\Sdk"
) | Where-Object { $_ -and (Test-Path -LiteralPath $_) }

if (!$PlatformJar) {
    foreach ($sdk in $SdkCandidates) {
        $p = Get-ChildItem -Path (Join-Path $sdk 'platforms') -Directory -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending | Select-Object -First 1
        if ($p) {
            $candidate = Join-Path $p.FullName 'android.jar'
            if (Test-Path -LiteralPath $candidate) { $PlatformJar = $candidate; break }
        }
    }
}
if (!$BuildTools) {
    foreach ($sdk in $SdkCandidates) {
        $bt = Get-ChildItem -Path (Join-Path $sdk 'build-tools') -Directory -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending | Select-Object -First 1
        if ($bt -and (Test-Path -LiteralPath (Join-Path $bt.FullName 'aapt.exe'))) {
            $BuildTools = $bt.FullName; break
        }
    }
}

if (!$PlatformJar -or !(Test-Path -LiteralPath $PlatformJar)) { throw 'Set -PlatformJar to the Android platform android.jar.' }
if (!$BuildTools -or !(Test-Path -LiteralPath (Join-Path $BuildTools 'aapt.exe'))) { throw 'Set -BuildTools to the Android build-tools directory.' }

Write-Output "Using PlatformJar: $PlatformJar"
Write-Output "Using BuildTools:  $BuildTools"

function Invoke-BuildStep {
    param([string]$Program, [string[]]$Arguments)
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed with exit code $LASTEXITCODE" }
}

$Build = Join-Path $PSScriptRoot 'build'
$Classes = Join-Path $Build 'classes'
$Dex = Join-Path $Build 'dex'
Remove-Item -Recurse -Force $Classes, $Dex -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $Build, $Classes, $Dex | Out-Null

$Sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Recurse -Filter '*.java' | ForEach-Object FullName)
$BootClasspath = $PlatformJar + ';' + (Join-Path $BuildTools 'core-lambda-stubs.jar')
Invoke-BuildStep 'javac' (@('-encoding','UTF-8','-source','8','-target','8','-bootclasspath',$BootClasspath,'-d',$Classes) + $Sources)

$ClassFiles = @(Get-ChildItem -LiteralPath $Classes -Recurse -Filter '*.class' | ForEach-Object FullName)
Invoke-BuildStep (Join-Path $BuildTools 'd8.bat') (@('--lib',$PlatformJar,'--min-api','26','--output',$Dex) + $ClassFiles)

$Unsigned = Join-Path $Build 'unsigned.apk'
$Aligned = Join-Path $Build 'aligned.apk'
$Output = Join-Path (Split-Path $PSScriptRoot -Parent) 'instantz.apk'
Remove-Item -Force $Unsigned, $Aligned, $Output -ErrorAction SilentlyContinue

Invoke-BuildStep (Join-Path $BuildTools 'aapt.exe') @('package','-f','-M','AndroidManifest.xml','-S','res','-I',$PlatformJar,'-F',$Unsigned)
Invoke-BuildStep 'jar' @('uf',$Unsigned,'-C',$Dex,'classes.dex')
Invoke-BuildStep (Join-Path $BuildTools 'zipalign.exe') @('-f','4',$Unsigned,$Aligned)

$Key = Join-Path $Build 'debug.keystore'
if (!(Test-Path -LiteralPath $Key)) {
    Invoke-BuildStep 'keytool' @('-genkeypair','-keystore',$Key,'-storepass','android','-keypass','android','-alias','androiddebugkey','-keyalg','RSA','-keysize','2048','-validity','10000','-dname','CN=Android Debug,O=Android,C=US')
}

Invoke-BuildStep (Join-Path $BuildTools 'apksigner.bat') @(
    'sign',
    '--ks',$Key,'--ks-pass','pass:android','--key-pass','pass:android',
    '--v1-signing-enabled','true',
    '--v2-signing-enabled','true',
    '--v3-signing-enabled','true',
    '--out',$Output,$Aligned
)
Invoke-BuildStep (Join-Path $BuildTools 'apksigner.bat') @('verify','--verbose',$Output)
Write-Output "Built $Output"
