# Spielt eine neue App-Version per USB auf den Rahmen.
# Nötig, weil die Frameo-Firmware (ro.vendor.custom_recover=1) normale Installationen
# fremder Apps blockt. Trick: die APK wird kurz über eine entbehrliche System-App
# eingeblendet, dann regulär installiert; der Neustart stellt alles wieder her.
param(
    [string]$Geraet,
    [string]$Apk,                                       # sonst neueste aus ausgabe\
    [string]$SystemApp = '/system/app/HCNDeviceTest/HCNDeviceTest.apk'
)
$ErrorActionPreference = 'Stop'
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { $adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" }

if (-not $Geraet) {
    Write-Host 'Angeschlossene Geraete (Kennung mit -Geraet angeben):'
    & $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '\S' }
    return
}
function Adb { & $adb -s $Geraet @args; if ($LASTEXITCODE) { throw "adb fehlgeschlagen: $args" } }
function Sh($c) { (& $adb -s $Geraet shell $c) -join "`n" }
function WarteDienst { for ($i = 0; $i -lt 90; $i++) { if ((Sh 'cmd package path android 2>/dev/null') -match 'package:') { return }; Start-Sleep 1 }; throw 'Paketdienst kam nicht hoch.' }

if (-not $Apk) {
    $Apk = (Get-ChildItem "$PSScriptRoot\ausgabe\fotorahmen-*.apk" -ErrorAction SilentlyContinue | Sort-Object { [int]($_.BaseName -replace '\D') } | Select-Object -Last 1).FullName
    if (-not $Apk) { throw 'Keine APK in "ausgabe". Erst neue-version.ps1 ausfuehren.' }
}
if ((Sh 'su 0 id') -notmatch 'uid=0') { throw 'Kein Root ueber ADB. Am Rahmen unter Einstellungen -> Ueber den ADB-/Beta-Zugriff einschalten.' }
if ((Sh "ls $SystemApp") -notmatch $SystemApp) { throw "Platzhalter-App $SystemApp nicht gefunden (anderes Modell?)." }
Write-Host "Installiere $(Split-Path $Apk -Leaf) auf $Geraet"

$soll = (Sh "su 0 sha256sum $SystemApp").Split(' ')[0]
Adb push $Apk /data/local/tmp/neu.apk | Out-Null
Sh 'su 0 chmod 644 /data/local/tmp/neu.apk' | Out-Null
try {
    Sh "su 0 mount -o bind /data/local/tmp/neu.apk $SystemApp" | Out-Null
    Sh 'su 0 setprop ctl.restart zygote' | Out-Null
    Start-Sleep 3; Adb wait-for-device; WarteDienst; Start-Sleep 3
    Write-Host 'Installiere...'
    $r = (& $adb -s $Geraet install -r $Apk 2>&1) -join "`n"
    if ($r -notmatch 'Success') { throw "Installation fehlgeschlagen: $r" }
} finally {
    Sh "su 0 umount $SystemApp 2>/dev/null" | Out-Null
    Sh 'su 0 rm -f /data/local/tmp/neu.apk' | Out-Null
}
Write-Host 'Neustart...'
Adb reboot; Start-Sleep 5; Adb wait-for-device; WarteDienst; Start-Sleep 3
$ist = (Sh "su 0 sha256sum $SystemApp").Split(' ')[0]
$ver = (Sh 'dumpsys package de.fotorahmen') -replace '(?s).*?versionName=(\S+).*', '$1'
if ($ist -ne $soll) { Write-Warning "ACHTUNG: System-App nicht wiederhergestellt! soll=$soll ist=$ist" }
elseif ((Sh 'pm path de.fotorahmen') -match 'data/app') { Write-Host "Fertig. Installiert: Version $ver, System-App wiederhergestellt." }
else { Write-Warning 'App nach Neustart nicht gefunden.' }
