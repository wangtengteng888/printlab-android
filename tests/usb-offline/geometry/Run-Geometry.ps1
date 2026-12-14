param(
    [Parameter(Mandatory)][string]$Sdk,
    [string]$Aar="$env:LOCALAPPDATA/LocalPrintBuild/pdfbox-android-2.0.27.0.aar"
)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$d=$PSScriptRoot
if ((Get-FileHash -LiteralPath $Aar).Hash -ne '30277F879CFD571DB2A137582C95516A0D4EA6778E945519BC58CA93D57D88C7') {throw 'Unexpected AAR'}
$geo="$d/build/geometry"
New-Item -ItemType Directory -Force -Path $geo |Out-Null
Push-Location $geo
try { & jar xf $Aar classes.jar } finally { Pop-Location }
$cp="$geo/classes.jar;$Sdk/platforms/android-35/android.jar"
& javac -encoding UTF-8 --release 8 -cp $cp -sourcepath "$d/../../../replica/src/main/java" -d $geo "$d/BandTest.java" "$d/StrokeTest.java"
& java '-Djava.awt.headless=true' -cp "$geo;$cp" org.localprint.mobile.BandTest |Tee-Object -FilePath "$geo/geometry-oracle.json"
& java '-Djava.awt.headless=true' -cp "$geo;$cp" org.localprint.mobile.StrokeTest |Tee-Object -FilePath "$geo/stroke-oracle.json"
