param(
    [string]$Sdk = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA LocalPrintBuild }),
    [string]$KeyStore,
    [string]$OutputDir = (Join-Path $PSScriptRoot 'dist'),
    [string]$PclUrl,
    [string]$PclSha256,
    [string]$PclTestCertificate,
    [switch]$Extended
)
$ErrorActionPreference = 'Stop'
$platform = Join-Path $Sdk 'platforms/android-35/android.jar'
$toolsDir = Join-Path $Sdk 'build-tools/35.0.0'
$root = $PSScriptRoot
if ($PclUrl -and !$Extended) {throw 'An external profile requires -Extended. The default USB build is offline.'}
if ($Extended -and !$PSBoundParameters.ContainsKey('OutputDir')) {
    $OutputDir = Join-Path $root 'dist-extended'
}
$bin = [IO.Path]::GetFullPath($OutputDir)
$pclCert = if ($PclTestCertificate) { (Resolve-Path -LiteralPath $PclTestCertificate).Path }
if (($PclUrl -or $PclSha256 -or $pclCert) -and
        ($PclUrl -notmatch '^https://[^\s]+$' -or $PclSha256 -notmatch '^[0-9a-f]{64}$')) {
    throw 'Provide the HTTPS URL and SHA-256 of the PCL device profile.'
}
$work = Join-Path ([IO.Path]::GetTempPath()) ('localprint-build-' + [guid]::NewGuid().ToString('N'))
$storeDir = Join-Path $env:LOCALAPPDATA 'LocalPrintBuild'
New-Item -Force -ItemType Directory $bin,$work,$storeDir | Out-Null
function Run([string]$command, [string[]]$arguments) {
    & $command @arguments
    if ($LASTEXITCODE -ne 0) { throw "$command exited $LASTEXITCODE" }
}
Push-Location $work
try {
    $flavor = if ($Extended) {'extended'} else {'main'}
    Copy-Item -LiteralPath (Join-Path $root "src/$flavor/AndroidManifest.xml") -Destination 'AndroidManifest.xml'
    Copy-Item -LiteralPath (Join-Path $root 'src/main/java') -Recurse -Destination 'src'
    if ($Extended) {
        Copy-Item -LiteralPath (Join-Path $root 'src/extended/PclDriver.java') -Destination 'src/org/localprint/mobile/PclDriver.java' -Force
    }
    $renderer = 'org/localprint/driver/postscript/PostScriptRenderer.java'
    Copy-Item -LiteralPath (Join-Path (Split-Path -Parent $root) "postscript-driver/src/main/java/$renderer") -Destination "src/$renderer"
    $pclRenderer = 'org/localprint/driver/pcl/PclRenderer.java'
    New-Item -ItemType Directory -Force 'src/org/localprint/driver/pcl' | Out-Null
    Copy-Item -LiteralPath (Join-Path (Split-Path -Parent $root) "pcl-driver/src/main/java/$pclRenderer") -Destination "src/$pclRenderer"
    if (Test-Path -LiteralPath (Join-Path $root 'src/main/res')) {
        Copy-Item -LiteralPath (Join-Path $root 'src/main/res') -Recurse -Destination 'res'
        Run "$toolsDir/aapt2.exe" @('compile','--dir','res','-o','res.zip')
    }
    $link = @('link','-I',$platform,'--manifest','AndroidManifest.xml','-o','base.apk')
    if (Test-Path res.zip) { $link += 'res.zip' }
    Run "$toolsDir/aapt2.exe" $link
    New-Item -ItemType Directory classes,dex | Out-Null
    $dependencies = @()
    $checks = @{
        'android-mail' = '12C4240AA3A4CCDA37C49B4E6B880A797A21E03A4F8C7421A1B51E0DB552B79C'
        'android-activation' = '285713B2B549F382F26A57919ECDDC4C83D9755737969FB7C006C905322BB253'
    }
    if (!$Extended) { $checks.Clear() }
    foreach ($lib in $checks.Keys) {
        $fileName = "$lib-1.6.7.jar"
        $jarPath = Join-Path $storeDir $fileName
        $upstream = "https://repo.maven.apache.org/maven2/com/sun/mail/$lib/1.6.7"
        if (!(Test-Path -LiteralPath $jarPath)) {
            Invoke-WebRequest "$upstream/$fileName" -OutFile $jarPath
        }
        if ((Get-FileHash $jarPath).Hash -ne $checks[$lib]) { throw "$fileName checksum mismatch" }
        $dependencies += $jarPath
        $notices = "assets/third-party/$lib"
        New-Item -ItemType Directory -Force $notices | Out-Null
        Run 'jar' @('xf',$jarPath,'META-INF/LICENSE.md','META-INF/NOTICE.md')
        foreach ($doc in 'LICENSE.md','NOTICE.md') {
            Copy-Item -LiteralPath "META-INF/$doc" -Destination "$notices/$doc"
            Run "$toolsDir/aapt.exe" @('add','base.apk',"$notices/$doc")
        }
        Set-Content -LiteralPath "$notices/SOURCE.txt" -Encoding ascii -Value "$upstream/$lib-1.6.7-sources.jar"
        Run "$toolsDir/aapt.exe" @('add','base.apk',"$notices/SOURCE.txt")
    }
    $repository = Split-Path -Parent $root
    $pdfBoxName = 'pdfbox-android-2.0.27.0.aar'
    $pdfBox = Join-Path $storeDir $pdfBoxName
    $pdfBoxHash = '30277F879CFD571DB2A137582C95516A0D4EA6778E945519BC58CA93D57D88C7'
    if (!(Test-Path -LiteralPath $pdfBox)) {
        $url = "https://repo.maven.apache.org/maven2/com/tom-roush/pdfbox-android/2.0.27.0/$pdfBoxName"
        Invoke-WebRequest $url -OutFile $pdfBoxName
        if ((Get-FileHash $pdfBoxName).Hash -ne $pdfBoxHash) { throw 'Invalid PDFBox download' }
        Copy-Item -LiteralPath $pdfBoxName -Destination $pdfBox
    }
    if ((Get-FileHash $pdfBox).Hash -ne $pdfBoxHash) { throw 'PDFBox checksum mismatch' }
    Run 'jar' @('xf',$pdfBox,'classes.jar','assets/com/tom_roush')
    $dependencies += (Join-Path $work 'classes.jar')
    $pdfBoxNotices = 'assets/third-party/pdfbox-android'
    Copy-Item -Recurse -LiteralPath (Join-Path $repository 'third-party/pdfbox-android') -Destination $pdfBoxNotices
    $pdfAssets = Get-ChildItem 'assets/com/tom_roush',$pdfBoxNotices -Recurse -File |
        ForEach-Object { $_.FullName.Substring($work.Length+1).Replace('\','/') }
    Run "$toolsDir/aapt.exe" (@('add','base.apk') + $pdfAssets)
    foreach ($doc in 'LICENSE','THIRD_PARTY_NOTICES.md') {
        $path = Join-Path $repository $doc
        if (Test-Path -LiteralPath $path -PathType Leaf) {
            Copy-Item -LiteralPath $path -Destination "assets/$doc"
            Run "$toolsDir/aapt.exe" @('add','base.apk',"assets/$doc")
        }
    }
    $sources = Get-ChildItem src -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
    if (!$Extended) {
        $sources = @('src/org/localprint/mobile/UsbPrintActivity.java','src/org/localprint/mobile/UsbPdfPreviewService.java')
    }
    $compilePath = (@($platform) + $dependencies) -join [IO.Path]::PathSeparator
    Run 'javac' (@('-encoding','UTF-8','--release','8','-sourcepath','src','-cp',$compilePath,'-d','classes') + $sources)
    Run 'jar' @('cf','app.jar','-C','classes','.')
    Run 'java' (@('-cp',"$toolsDir/lib/d8.jar",'com.android.tools.r8.D8','--lib',$platform,'--min-api','23','--output','dex','app.jar') + $dependencies)
    Copy-Item 'dex/classes.dex' 'classes.dex'
    Run "$toolsDir/aapt.exe" @('add','base.apk','classes.dex')
    $devStore = if ($KeyStore) { $KeyStore } else { Join-Path $storeDir 'localprint-debug.p12' }
    if ($KeyStore -and !(Test-Path -LiteralPath $devStore)) { throw 'Requested signing keystore was not found' }
    if (!(Test-Path -LiteralPath $devStore)) {
        Run 'keytool' @('-genkeypair','-alias','localprint','-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Local Print Debug','-keystore',$devStore,'-storetype','PKCS12','-storepass','android')
    }
    if ($Extended) {
    $driverBuild = Join-Path (Split-Path -Parent $root) 'postscript-driver/build.ps1'
    & $driverBuild -Sdk $Sdk -KeyStore $devStore -OutputDir (Join-Path $work 'driver')
    Copy-Item -LiteralPath 'driver/postscript.apk' -Destination 'assets/usb-postscript.apk'
    Run "$toolsDir/aapt.exe" @('add','base.apk','assets/usb-postscript.apk')
    }
    if ($PclUrl) {
        @("url=$PclUrl","sha256=$($PclSha256.ToLowerInvariant())","testCert=$([bool]$pclCert)".ToLowerInvariant()) |
            Set-Content -Encoding ascii 'assets/pcl-source.properties'
        Run "$toolsDir/aapt.exe" @('add','base.apk','assets/pcl-source.properties')
        if ($pclCert) {
            Copy-Item -LiteralPath $pclCert -Destination 'assets/pcl-test-ca.crt'
            Run "$toolsDir/aapt.exe" @('add','base.apk','assets/pcl-test-ca.crt')
        }
    } else {
        $m329Profile = Join-Path (Split-Path -Parent $root) 'server/m329-pcl5.properties'
        Copy-Item -LiteralPath $m329Profile -Destination 'assets/m329-pcl5.properties'
        Run "$toolsDir/aapt.exe" @('add','base.apk','assets/m329-pcl5.properties')
    }
    Run "$toolsDir/zipalign.exe" @('-p','4','base.apk','aligned.apk')
    $signer = "$toolsDir/lib/apksigner.jar"
    Run 'java' @('-jar',$signer,'sign','--ks',$devStore,'--ks-pass','pass:android','--out','localprint-debug.apk','aligned.apk')
    Run 'java' @('-jar',$signer,'verify','--verbose','localprint-debug.apk')
    Copy-Item -Force 'localprint-debug.apk' (Join-Path $bin 'localprint-debug.apk')
    Get-FileHash (Join-Path $bin 'localprint-debug.apk')
} finally {
    Pop-Location
    if ($work -and [IO.Path]::GetDirectoryName([IO.Path]::GetFullPath($work)) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and [IO.Path]::GetFileName($work) -match '^localprint-build-[0-9a-f]{32}$') {
        Remove-Item -LiteralPath $work -Recurse -Force
    }
}
