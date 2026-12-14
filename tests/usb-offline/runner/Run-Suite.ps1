param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$Sdk,
    [Parameter(Mandatory)][string]$FridaServerXz,
    [Parameter(Mandatory)][string]$Plan,
    [Parameter(Mandatory)][string]$ApkSha256,
    [string]$Emulator,
    [string]$SystemImage,
    [string]$LabRoot = (Join-Path $env:TEMP 'printlab-replay'),
    [string]$ReuseAvdHome,
    [string]$ReuseAvdName,
    [string]$Python = 'python',
    [ValidateSet('A4','Letter')][string]$Paper = 'A4',
    [ValidateRange(5554,5682)][int]$Port = 5588,
    [ValidateRange(1024,65535)][int]$FridaPort = 27044
)
$ErrorActionPreference = 'Stop'
$apkHash = $ApkSha256.ToLowerInvariant()
$serverHash = 'dd1b803e4294f9aabc02daa351690d8b81d8eeb6fcbd712f9378abbe9b4c0928'
$Apk = (Resolve-Path -LiteralPath $Apk).Path
$Sdk = (Resolve-Path -LiteralPath $Sdk).Path
$FridaServerXz = (Resolve-Path -LiteralPath $FridaServerXz).Path
if ((Get-FileHash -LiteralPath $Apk).Hash -ne $apkHash) { throw 'APK SHA-256 does not match the supplied hash.' }
if ((Get-FileHash -LiteralPath $FridaServerXz).Hash -ne $serverHash) { throw 'Expected frida-server-16.5.9-android-x86.xz.' }
if (!$Emulator) { $Emulator = Join-Path $Sdk 'emulator/emulator.exe' }
if (!$SystemImage) { $SystemImage = Join-Path $Sdk 'system-images/android-25/default/x86' }
$Emulator = (Resolve-Path -LiteralPath $Emulator).Path
$SystemImage = (Resolve-Path -LiteralPath $SystemImage).Path
$adb = (Resolve-Path -LiteralPath (Join-Path $Sdk 'platform-tools/adb.exe')).Path
if (!(Test-Path -LiteralPath (Join-Path $SystemImage 'system.img') -PathType Leaf)) {
    throw 'Provide the directory of the Android API 25 default x86 system image.'
}

if (($Port % 2) -ne 0 -or $FridaPort -in @($Port,($Port + 1))) { throw 'Choose an even console port and a separate Frida port.' }
$serial = "emulator-$Port"
$busy = @($Port,($Port + 1),$FridaPort)
if ((& $adb devices) -match "^$serial\s" -or (Get-NetTCPConnection -LocalPort $busy -State Listen -ErrorAction SilentlyContinue)) {
    throw 'A replay port is in use. Choose a different -Port or -FridaPort.'
}
$null = New-Item -ItemType Directory -Path $LabRoot -Force
$LabRoot = (Resolve-Path -LiteralPath $LabRoot).Path
if (@($Emulator,$SystemImage,$LabRoot) -match '[^\x20-\x7e]') {
    throw 'Use ASCII paths for the emulator, system image and -LabRoot.'
}

function Run-Checked([string]$Program, [string[]]$ArgList) {
    & $Program @ArgList
    if ($LASTEXITCODE -ne 0) { throw "$Program failed with exit code $LASTEXITCODE" }
}

function Invoke-Guest([string[]]$ArgList) {
    Run-Checked $adb (@('-s',$serial) + $ArgList)
}

$id = [guid]::NewGuid().ToString('N')
$paperKey = $Paper.ToLowerInvariant()
$work = Join-Path $LabRoot "$paperKey-$id"
$catalogue = Join-Path $work 'catalogue'
$name = "LocalPrint-$id"
if ([bool]$ReuseAvdHome -ne [bool]$ReuseAvdName) {
    throw 'Specify both the existing AVD home and its name for reuse.'
}
if ($ReuseAvdHome) {
    $ReuseAvdHome = (Resolve-Path -LiteralPath $ReuseAvdHome).Path
    if ($ReuseAvdHome -match '[^\x20-\x7e]' -or $ReuseAvdName -notmatch '^[A-Za-z0-9_-]+$') {
        throw 'Use an ASCII AVD home and a valid AVD name.'
    }
    $name = $ReuseAvdName
}
$runs = Get-Content -LiteralPath $Plan -Raw | ConvertFrom-Json
foreach ($run in $runs) {
    if ($run.sha256 -and (Get-FileHash -LiteralPath $run.pdf).Hash -ne $run.sha256) {
        throw "Unexpected PDF for $($run.name)"
    }
}
$oldHome = $env:ANDROID_HOME
$oldAvd = $env:ANDROID_AVD_HOME
$env:ANDROID_HOME = $Sdk
$env:ANDROID_AVD_HOME = if ($ReuseAvdHome) { $ReuseAvdHome } else { Join-Path $work 'avd' }
$avd = Join-Path $env:ANDROID_AVD_HOME "$name.avd"

try {
    New-Item -ItemType Directory -Path $work -Force | Out-Null
    Run-Checked $Python @('-B','-c','import frida,lzma,shutil,sys; assert frida.__version__ == "16.5.9"; a=lzma.open(sys.argv[1]); b=open(sys.argv[2],"wb"); shutil.copyfileobj(a,b); b.close(); a.close()',
        $FridaServerXz, "$work/frida-server")
    if ($ReuseAvdHome) {
        $ini = Join-Path $env:ANDROID_AVD_HOME "$name.ini"
        if (!(Test-Path -LiteralPath "$avd/config.ini" -PathType Leaf) -or
            !(Test-Path -LiteralPath $ini -PathType Leaf) -or
            !((Get-Content -LiteralPath $ini) -contains "path=$avd")) {
            throw 'The AVD registration must point to its existing directory.'
        }
    } else {
        New-Item -ItemType Directory -Path $avd -Force | Out-Null
        @("AvdId=$name",'abi.type=x86','hw.cpu.arch=x86','hw.cpu.ncore=2','hw.ramSize=1536',
          'hw.lcd.width=540','hw.lcd.height=960','hw.lcd.density=240','hw.keyboard=yes',
          'image.sysdir.1=system-images/android-25/default/x86/','disk.dataPartition.size=6442450944',
          'PlayStore.enabled=false','hw.audioInput=no','hw.audioOutput=no','tag.id=default') |
            Set-Content -LiteralPath "$avd/config.ini" -Encoding ascii
        @('avd.ini.encoding=UTF-8',"path=$avd",'target=android-25') |
            Set-Content -LiteralPath "$env:ANDROID_AVD_HOME/$name.ini" -Encoding ascii
    }
    $launch = @{
        FilePath = $Emulator
        ArgumentList = @('-avd',$name,'-sysdir',('"{0}"' -f $SystemImage),'-no-window','-no-snapshot',
            '-no-audio','-no-boot-anim','-port',"$Port",'-gpu','swiftshader_indirect')
        WorkingDirectory = Split-Path -Parent $Emulator
        WindowStyle = 'Hidden'
        RedirectStandardOutput = "$work/boot.log"
        RedirectStandardError = "$work/boot.err"
        PassThru = $true
    }
    $vm = Start-Process @launch
    Write-Host "Replay folder: $work"
    Run-Checked $Python @('-B',"$PSScriptRoot/wait-guest.py",$adb,$serial,$name,"$work/boot.log")
    Invoke-Guest @('shell','settings','put','global','airplane_mode_on','1')
    Invoke-Guest @('shell','su','0','am','broadcast','-a','android.intent.action.AIRPLANE_MODE','--ez','state','true')
    foreach ($tool in 'iptables','ip6tables') {
        $rule = @('OUTPUT','!','-o','lo','-j','REJECT')
        & $adb -s $serial shell su 0 $tool -w -C @rule 2>$null
        if ($LASTEXITCODE -ne 0) {
            Invoke-Guest (@('shell','su','0',$tool,'-w','-I') + $rule)
        }
    }
    $offline = $false
    for ($i = 0; $i -lt 15; $i++) {
        $offline = [bool]((& $adb -s $serial shell dumpsys connectivity) -match 'Active default network: none')
        if ($offline) { break }
        Start-Sleep -Seconds 1
    }
    if (!$offline) { throw 'The Android guest still has a default network.' }
    if ($ReuseAvdHome -and ((& $adb -s $serial shell pm list packages org.localprint.mobile) -contains 'package:org.localprint.mobile')) {
        Invoke-Guest @('uninstall','org.localprint.mobile')
    }
    Invoke-Guest @('push',"$work/frida-server",'/data/local/tmp/frida-server')
    Invoke-Guest @('shell','chmod','755','/data/local/tmp/frida-server')
    Invoke-Guest @('forward',"tcp:$FridaPort",'tcp:27042')
    $debug = @{
        FilePath = $adb
        ArgumentList = @('-s',$serial,'shell','su','0','/data/local/tmp/frida-server','-l','127.0.0.1:27042')
        WindowStyle = 'Hidden'
        RedirectStandardOutput = "$work/frida.log"
        RedirectStandardError = "$work/frida.err"
    }
    Start-Process @debug
    Start-Sleep -Seconds 2
    foreach ($run in $runs) {
        if ($run.name -notmatch "^[a-z][a-z0-9-]+$") { throw "Invalid test case name" }
        $fixture = (Resolve-Path -LiteralPath $run.fixtures).Path
        $pdf = (Resolve-Path -LiteralPath $run.pdf).Path
        $catalogue = Join-Path $work $run.name
        $entry = if ($run.runner) { (Resolve-Path -LiteralPath $run.runner).Path } else { "$PSScriptRoot/replay.py" }
        $batchApk = if ($run.apk) { (Resolve-Path -LiteralPath $run.apk).Path } else { $Apk }
        $batchSha = if ($run.apk) { [string]$run.apk_sha256 } else { $apkHash }
        $replay = @('-B',$entry,$fixture,$batchApk,$catalogue,'--pdf',$pdf,'--apk-sha256',$batchSha,
            '--adb',$adb,'--serial',$serial,'--avd',$name,'--frida',"127.0.0.1:$FridaPort")
        Run-Checked $Python $replay
        Write-Host "Catalogue: $catalogue"
        Invoke-Guest @('uninstall','org.localprint.mobile')
    }
} finally {
    if ((& $adb -s $serial emu avd name 2>$null | Select-Object -First 1) -eq $name) {
        & $adb -s $serial forward --remove "tcp:$FridaPort" 2>$null | Out-Null
        & $adb -s $serial emu kill 2>$null | Out-Null
    }
    $env:ANDROID_HOME = $oldHome
    $env:ANDROID_AVD_HOME = $oldAvd
}
