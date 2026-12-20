# Richtet den Bilderrahmen per ADB ein. Ohne -Geraet wird nur gezeigt, was angeschlossen ist.
param(
    [string]$Geraet,                 # Kennung aus "adb devices"
    [string]$Schluessel,             # JSON-Datei des Google-Dienstkontos
    [string]$FotoOrdner,             # Link oder ID des Foto-Ordners
    [string]$UpdateOrdner = '',      # Link oder ID des Ordners fuer OTA-Updates
    [string]$AusUm = '21:00',
    [int]$SekundenProBild = 20,
    [int]$NachlaufMinuten = 60,      # so lange laeuft er, wenn abends nach der Abschaltzeit eingeschaltet wird
    [string]$FrameoPaket = 'net.frameo.frame',
    [string]$Apk,
    [string]$ApiBasis = '',          # nur fuer Tests mit der Debug-Version
    [switch]$Ja
)
$ErrorActionPreference = 'Stop'
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { $adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" }

if (-not $Geraet) {
    Write-Host 'Angeschlossene Geraete (Kennung mit -Geraet angeben):'
    foreach ($z in (& $adb devices | Select-Object -Skip 1)) {
        if ($z -match '^(\S+)\s+device$') {
            $s = $Matches[1]
            Write-Host ("  {0}   {1} {2}, Android {3}" -f $s, (& $adb -s $s shell getprop ro.product.manufacturer), (& $adb -s $s shell getprop ro.product.model), (& $adb -s $s shell getprop ro.build.version.release))
        } elseif ($z -match '^(\S+)\s+(\S+)') { Write-Host "  $($Matches[1])   $($Matches[2])" }
    }
    return
}
function Adb { & $adb -s $Geraet @args; if ($LASTEXITCODE) { throw "adb fehlgeschlagen: $args" } }
function OrdnerId([string]$t) {
    if ($t -match '/folders/([\w-]+)') { return $Matches[1] }
    if ($t -match '^[\w-]+$') { return $t }
    throw "Das ist kein Drive-Ordner: $t"
}

if (-not $Schluessel -or -not $FotoOrdner) { throw 'Bitte -Schluessel und -FotoOrdner angeben.' }
$konto = Get-Content -Raw $Schluessel | ConvertFrom-Json
if ($konto.type -ne 'service_account' -or -not $konto.private_key) { throw 'Das ist keine Schluesseldatei eines Dienstkontos.' }
$config = [ordered]@{
    ordner = OrdnerId $FotoOrdner; updateOrdner = $(if ($UpdateOrdner) { OrdnerId $UpdateOrdner } else { '' })
    ausUm = $AusUm; nachlaufMinuten = $NachlaufMinuten; sekundenProBild = $SekundenProBild; frameoPaket = $FrameoPaket
    dienstkonto = [ordered]@{ client_email = $konto.client_email; private_key = $konto.private_key; token_uri = $konto.token_uri }
}
if ($ApiBasis) { $config.apiBasis = $ApiBasis }
if (-not $Apk) {
    $neu = Get-ChildItem "$PSScriptRoot\ausgabe\fotorahmen-*.apk" -ErrorAction SilentlyContinue | Sort-Object { [int]($_.BaseName -replace '\D') } | Select-Object -Last 1
    if (-not $neu) { throw 'Keine APK in "ausgabe". Erst neue-version.ps1 ausfuehren.' }
    $Apk = $neu.FullName
}

$sdk = [int](Adb shell getprop ro.build.version.sdk)
Write-Host ("Geraet: {0} {1}, Android {2} (API {3})" -f (Adb shell getprop ro.product.manufacturer), (Adb shell getprop ro.product.model), (Adb shell getprop ro.build.version.release), $sdk)
if ($sdk -lt 23) { throw 'Android ist zu alt, noetig ist mindestens Android 6.' }
if (-not $Ja -and (Read-Host 'Ist das wirklich der Bilderrahmen? Die App uebernimmt das Geraet. (ja/nein)') -ne 'ja') { return }

Write-Host '1/4 App installieren'
$inst = (& $adb -s $Geraet install -r $Apk 2>&1) -join "`n"
if ($inst -notmatch 'Success') {
    $gesperrt = $inst -match 'not allow to install' -or $inst -match 'custom_recover'
    $vorhanden = ((& $adb -s $Geraet shell pm path de.fotorahmen 2>$null) -join "`n") -match 'package:'
    if ($gesperrt -and $vorhanden) {
        Write-Warning 'Installationssperre aktiv, App ist aber schon da - weiter mit den Einstellungen.'
    } elseif ($gesperrt) {
        throw "Installationssperre aktiv. Erst die APK per Einblend-Trick aufspielen:`n  .\aktualisieren.ps1 -Geraet $Geraet`nDanach dieses Skript erneut ausfuehren."
    } else {
        throw "Installation fehlgeschlagen: $inst"
    }
}
Adb shell am start -n de.fotorahmen/.MainActivity | Out-Null
$ziel = '/sdcard/Android/data/de.fotorahmen/files'
for ($i = 0; $i -lt 30; $i++) {
    & $adb -s $Geraet shell "ls -d $ziel" 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) { break }
    Start-Sleep -Milliseconds 500
}

Write-Host '2/4 Einstellungen uebertragen'
$tmp = [IO.Path]::GetTempFileName()
try {
    [IO.File]::WriteAllText($tmp, ($config | ConvertTo-Json -Depth 5))
    Adb push $tmp "$ziel/config.json" | Out-Null
} finally { Remove-Item $tmp -Force }

Write-Host '3/4 Geraeteverwalter-Rechte geben'
$besitzer = (Adb shell dumpsys device_policy) -join "`n"
if ($besitzer -match 'Device Owner:[\s\S]{0,200}de\.fotorahmen') { Write-Host '    schon vorhanden' }
else {
    $antwort = (& $adb -s $Geraet shell dpm set-device-owner de.fotorahmen/.AdminReceiver 2>&1) -join "`n"
    if ($antwort -match 'Success') { Write-Host '    ok' }
    else {
        Write-Warning "Nicht moeglich: $antwort"
        Write-Warning 'Fotos laufen trotzdem, aber ohne OTA-Updates, ohne Kiosksperre und ohne echtes Ausschalten.'
        Write-Warning 'Haeufigste Ursache: Auf dem Geraet ist ein Konto angemeldet.'
    }
}

# Overlay-Recht fuer den schwebenden "Zurueck zum Rahmen"-Knopf ueber den Einstellungen (best effort, braucht Root).
& $adb -s $Geraet shell appops set de.fotorahmen SYSTEM_ALERT_WINDOW allow 2>$null | Out-Null

Write-Host '4/4 App starten'
Adb shell am start -n de.fotorahmen/.MainActivity | Out-Null
for ($i = 0; $i -lt 20; $i++) {
    & $adb -s $Geraet shell "ls $ziel/config.json" 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) { Write-Host 'Fertig. Die App hat die Einstellungen uebernommen.'; return }
    Start-Sleep -Milliseconds 500
}
Write-Warning 'Die App hat die Einstellungen noch nicht uebernommen. Bitte auf den Bildschirm des Rahmens schauen.'
