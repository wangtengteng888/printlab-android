param(
    [string]$Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA LocalPrintBuild }),
    [string]$KeyStore = $(Join-Path $env:LOCALAPPDATA 'LocalPrintBuild/localprint-debug.p12'),
    [string]$OutputDir = $(Join-Path $PSScriptRoot 'dist'),
    [ValidateSet('postscript','pcl')] [string]$Driver = 'postscript'
)
$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath $KeyStore)) { throw 'Build the host first and supply the same debug signing keystore.' }
$keyFile=(Resolve-Path -LiteralPath $KeyStore).Path
$platform=Join-Path $Sdk 'platforms/android-35/android.jar'
$bt=Join-Path $Sdk 'build-tools/35.0.0'
$src=if ($Driver -eq 'pcl') { Join-Path (Split-Path -Parent $PSScriptRoot) 'pcl-driver/src/main' } else { Join-Path $PSScriptRoot 'src/main' }
$dist=[IO.Path]::GetFullPath($OutputDir)
$scratch=Join-Path ([IO.Path]::GetTempPath()) ('lp-ps-build-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force $dist,$scratch | Out-Null
function Run([string]$command,[string[]]$arguments) {
    & $command @arguments
    if($LASTEXITCODE -ne 0) {throw "$command exited $LASTEXITCODE"}
}
Push-Location $scratch
try {
    New-Item -ItemType Directory classes,dex | Out-Null
    Copy-Item -LiteralPath (Join-Path $src 'AndroidManifest.xml') -Destination 'AndroidManifest.xml'
    Copy-Item -LiteralPath (Join-Path $src 'java') -Recurse -Destination 'java'
    Run "$bt/aapt2.exe" @('link','-I',$platform,'--manifest','AndroidManifest.xml','-o','base.apk')
    $sources=(Get-ChildItem java -Filter '*.java' -Recurse).FullName
    Run 'javac' (@('--release','8','-encoding','UTF-8','-cp',$platform,'-d','classes')+$sources)
    Run 'jar' @('cf','ps.jar','-C','classes','.')
    Run 'java' @('-cp',"$bt/lib/d8.jar",'com.android.tools.r8.D8','--lib',$platform,'--min-api','23','--output','dex','ps.jar')
    Copy-Item 'dex/classes.dex' 'classes.dex'
    Run "$bt/aapt.exe" @('add','base.apk','classes.dex')
    $license = Join-Path (Split-Path -Parent $PSScriptRoot) 'LICENSE'
    if (Test-Path -LiteralPath $license -PathType Leaf) {
        New-Item -ItemType Directory -Path assets | Out-Null
        Copy-Item -LiteralPath $license -Destination 'assets/LICENSE'
        Run "$bt/aapt.exe" @('add','base.apk','assets/LICENSE')
    }
    Run "$bt/zipalign.exe" @('-p','4','base.apk','aligned.apk')
    $apk="$Driver.apk"
    Run 'java' @('-jar',"$bt/lib/apksigner.jar",'sign','--ks',$keyFile,'--ks-pass','pass:android','--out',$apk,'aligned.apk')
    Run 'java' @('-jar',"$bt/lib/apksigner.jar",'verify','--verbose',$apk)
    Copy-Item -LiteralPath $apk -Destination (Join-Path $dist $apk) -Force
    Get-FileHash (Join-Path $dist $apk)
} finally {
    Pop-Location
    if ([IO.Path]::GetDirectoryName([IO.Path]::GetFullPath($scratch)) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and
        [IO.Path]::GetFileName($scratch) -match '^lp-ps-build-[0-9a-f]{32}$') { Remove-Item -LiteralPath $scratch -Recurse -Force }
}
