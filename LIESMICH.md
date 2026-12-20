# Fotorahmen für den Pexar 2K 11"

*English version: **[README.md](README.md)***

Zeigt Fotos aus einem Google-Drive-Ordner (auch aus Unterordnern) in zufälliger Reihenfolge. Jedes Foto kommt einmal dran, bevor neu gemischt wird.

**Bedienung:** zwei große Knöpfe, „Zurück" und „Weiter", sowie ein Pause/Play-Knopf. Wischen geht auch. Alles andere ist gesperrt.

**Info-Zeile:** unten stehen Aufnahmedatum und Ort des Bildes (der Ort wird aus den GPS-Daten des Fotos über OpenStreetMap ermittelt und je Foto zwischengespeichert). Das Bild wird im Platz darüber zentriert.

**Ein und aus:** Einschalten mit dem Knopf am Gerät, ausschalten ebenso oder automatisch um 21 Uhr. Wer abends nach 21 Uhr selbst einschaltet, bekommt noch eine Stunde.

**Ohne Internet** laufen die schon geladenen Fotos weiter.

## 1. Google-Zugang anlegen (einmalig)

Der Rahmen bekommt ein eigenes „Dienstkonto" und sieht nur den Ordner, den du dafür freigibst.

1. <https://console.cloud.google.com> öffnen, oben ein neues Projekt anlegen, z. B. `Bilderrahmen`.
2. „APIs & Dienste" → „Bibliothek" → **Google Drive API** → aktivieren.
3. „IAM & Verwaltung" → „Dienstkonten" → Dienstkonto erstellen, z. B. `rahmen`. Rollen sind nicht nötig.
4. Dienstkonto öffnen → „Schlüssel" → „Schlüssel hinzufügen" → „Neuen Schlüssel erstellen" → **JSON**. Die Datei wird heruntergeladen.
5. In Google Drive den Ordner `Bilderrahmen` für die E-Mail-Adresse des Dienstkontos freigeben (`…@….iam.gserviceaccount.com`), Rolle **Betrachter**.

Die JSON-Datei ist ein Zugangsschlüssel: nicht in Drive legen und nicht weitergeben.

## 2. Ordner

`Meine Ablage\Bilderrahmen\Fotos` enthält die Bilder, gern mit Unterordnern. `Meine Ablage\Bilderrahmen\Updates` enthält neue App-Versionen.

Videos und Drive-Verknüpfungen werden übersprungen. Neue Fotos erscheinen beim Einschalten, sonst spätestens nach einer Stunde. In Drive gelöschte Fotos verschwinden auch auf dem Rahmen.

## 3. Rahmen einrichten (einmalig, per USB)

Am Rahmen unter Einstellungen → Über den ADB-Zugriff einschalten. Dann die Kennung anzeigen:

    .\einrichten.ps1

Und einrichten, mit den Links der beiden Drive-Ordner aus dem Browser:

    .\einrichten.ps1 -Geraet KENNUNG -Schluessel C:\Pfad\schluessel.json -FotoOrdner "https://drive.google.com/drive/folders/…" -UpdateOrdner "https://drive.google.com/drive/folders/…"

Optional: `-AusUm 21:30`, `-SekundenProBild 30`, `-NachlaufMinuten 60`. Zum Ändern das Skript einfach noch einmal ausführen.

> **Voraussetzungen:** Windows mit PowerShell, die Android-Plattform-Tools (`adb`) im `PATH`,
> sowie JDK + Android-SDK zum Bauen. Beim Anstecken des Rahmens kann Windows mehrfach den
> „Programmkompatibilitätsassistent" zeigen: der Treiber `usb2ser.sys` könne wegen einer
> Sicherheitseinstellung nicht geladen werden. Das ist die **Speicherintegrität / Core
> Isolation** von Windows, die einen alten USB-seriell-Treiber blockt — **für ADB wird er
> nicht gebraucht**, einfach auf „Abbrechen" klicken.

## Service-Menü

Ecke **oben links fünf Sekunden halten**: Zustand, WLAN einstellen, Foto-Datenbank aktualisieren, Android-Einstellungen, zurück zu Frameo.

Der Rahmen hat **keine Navigationsleiste**. In den WLAN-Einstellungen gibt es oben links einen ←-Pfeil zurück zur App. Manche Seiten (z. B. die Einstellungen-Startseite) haben aber keinen — damit man nie festhängt, **holt sich die App nach zwei Minuten von selbst wieder den Vordergrund**. Das setzt voraus, dass die App Device Owner ist und das Recht „Über anderen Apps anzeigen" (`SYSTEM_ALERT_WINDOW`) hat; `einrichten.ps1` setzt es per Root. (Ein schwebender Zurück-Knopf wäre schöner, aber Android blendet fremde Overlays über der Einstellungen-App aus Sicherheitsgründen aus.)

## Neue Version aufspielen

**Wichtig für den Pexar PX-110:** Die Frameo-Firmware (`ro.vendor.custom_recover=1`) verbietet jede
Installation fremder Apps, auch die Selbst-Aktualisierung. Automatisches OTA über Drive ist auf diesem
Rahmen deshalb **nicht möglich** — dafür wird bei der Einrichtung kein `-UpdateOrdner` gesetzt.

Updates laufen über USB, mit demselben Einblend-Trick wie die Erstinstallation:

    .\neue-version.ps1        # baut die nächste Version nach ausgabe\
    .\aktualisieren.ps1 -Geraet KENNUNG

`aktualisieren.ps1` blendet die neue APK kurz über eine System-App ein, installiert sie regulär und
stellt nach dem Neustart alles wieder her (prüft die Prüfsumme der System-App). Dauer ca. 2 Minuten.

Die App behält bei einem Update ihre Einstellungen und ihren Geräteverwalter-Status.

**Den Ordner `signatur` unbedingt sichern.** Jede neue Version muss mit demselben Schlüssel signiert
sein wie die installierte, sonst lehnt Android das Update ab.

## Signieren (einmalig)

Eigenen Schlüssel anlegen und dauerhaft aufheben:

    keytool -genkeypair -v -keystore signatur\fotorahmen.jks -alias fotorahmen -keyalg RSA -keysize 2048 -validity 10000

Dann `signatur\signatur.properties` mit einer Zeile anlegen (siehe `signatur.properties.beispiel`):

    passwort=DEIN_KEYSTORE_PASSWORT

Der ganze Ordner `signatur/` ist aus Git ausgeschlossen.

## Für ein anderes Gerät anpassen

| Was | Wo | Hinweis |
|-----|----|---------|
| **Gerätekennung** | `-Geraet` | Skript ohne `-Geraet` aufrufen, um Geräte zu listen. |
| **„Platzhalter"-System-App** (gesperrte Rahmen) | `aktualisieren.ps1 -SystemApp /system/app/…/X.apk` | Standard ist `HCNDeviceTest` (beim PX-110 vorhanden). Bei anderen Rahmen eine entbehrliche System-App wählen: `adb shell ls /system/app` bzw. `/system/priv-app`, eine Hersteller-Test-App nehmen und den vollen Pfad zur `.apk` angeben. Das Skript prüft und stellt sie wieder her. |
| **Frameo-Paket** | `-FrameoPaket` (Standard `net.frameo.frame`) | Die zu versteckende Stock-App. |
| **Zeiten** | `-SekundenProBild`, `-AusUm`, `-NachlaufMinuten` | |
| **App-Paketname** | `applicationId` in `app/build.gradle` (`de.fotorahmen`) | Beim Ändern auch die Komponentennamen in den Skripten (`de.fotorahmen/.MainActivity`, `.AdminReceiver`) und im Manifest anpassen. |
| **Android-Versionen** | `app/build.gradle` | `minSdk 23` (Android 6), `targetSdk 30`, `compileSdk 36`. |

Schlägt `dpm set-device-owner` fehl, ist meist ein Konto auf dem Rahmen angemeldet — erst
abmelden. Ohne Geräteverwalter laufen die Fotos trotzdem, aber ohne Kiosksperre, ohne
echtes Ausschalten und ohne Verstecken von Frameo.
