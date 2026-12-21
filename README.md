# Fotorahmen — a custom photo-frame app for Frameo-based Android frames

*Deutsche Version: **[LIESMICH.md](LIESMICH.md)***

A tiny, senior-friendly digital photo frame app for cheap Android frames that run the
**Frameo** software (tested on the **Pexar by Lexar 2K 11" / PX-110**). It replaces the
stock Frameo experience with a full-screen slideshow pulled from a **Google Drive** folder.

I built it for my mother. It does exactly one thing well: show the family photos, with big,
clear buttons and nothing to get lost in.

## What it does

- Shows photos from one Google Drive folder (incl. **subfolders**) in **random order** —
  every photo is shown once before the deck reshuffles.
- **Two big buttons** (Back / Next) in the bottom corners; swiping works too. A
  **Pause/Play** button sits next to Next.
- An **info line** at the bottom shows each photo's **capture date and place** (place is
  reverse-geocoded from the photo's GPS via OpenStreetMap, cached per photo). The image is
  centered in the space above.
- **On/off:** turn on with the device button, off the same way or **automatically at 21:00**.
  Turning it on late in the evening grants one more hour.
- **Offline-tolerant:** already-downloaded photos keep playing without internet.
- **Kiosk:** runs as Device Owner — real screen-off, Frameo hidden, everything else locked.

The app's UI text is **German** (strings live in the Java sources, e.g.
`MainActivity.java` / `Infos.java`); translating is straightforward if you want.

## Why this project exists — the install lock

These frames ship Frameo on top of Android. On the PX-110 the firmware sets
`ro.vendor.custom_recover=1`, which patches `PackageManagerService` so that **only system
apps may be installed** — every normal install (and every self-update) is rejected with
*"Package … is not allow to install"*, **even with root**.

So there is **no over-the-air update path** on such a frame. Installing this app, and every
later version, is done over USB with a bind-mount trick (see below). If your frame does
*not* have this lock, a plain `adb install` just works and you can ignore all of that.

> You are installing your own app on a frame you own. That's all this is. These frames are
> also known to be insecure out of the box (some Uhale-based models even fetch code at
> boot), so replacing the stock software with something you control is a reasonable thing
> to do.

## Requirements

- Windows with **PowerShell** and the Android **platform-tools** (`adb`) on `PATH`
  (or installed under `%LOCALAPPDATA%\Android\Sdk\platform-tools`).
- A JDK + the Android SDK for building (the project uses the Gradle wrapper).
- The frame with **ADB enabled** (Settings → *About* → tap to enable ADB/beta access).
  For a locked frame you also need **root over ADB** (`adb shell su 0 id` → `uid=0`).
- A **Google Cloud service account** key (JSON) — see *Google Drive setup* below.
- Your own **signing keystore** — see *Signing*.

The tooling here is **Windows + PowerShell**; on macOS/Linux you'd need to port the two
`.ps1` scripts (the `adb` commands inside them are the same).

> **Harmless Windows dialog:** when the frame is plugged in, Windows may repeatedly pop up
> *"Programmkompatibilitätsassistent — Ein Treiber kann auf diesem Gerät nicht geladen
> werden"* for `usb2ser.sys` ("a security setting prevents this driver from loading").
> That's Windows **Memory Integrity / Core Isolation** blocking an old USB-serial driver;
> **ADB does not need it**, so just click *Abbrechen / Cancel*. Everything here works
> regardless.

## Build

```powershell
.\neue-version.ps1        # builds the next version into ausgabe\fotorahmen-<n>.apk
```

`neue-version.ps1` runs the unit tests, builds a signed release, copies it to `ausgabe\`
and bumps `version.txt`. `versionName` is `1.<versionCode>`.

## Install & configure

**On a frame without the install lock** — one command does everything (install + config +
Device Owner):

```powershell
.\einrichten.ps1 -Geraet KENNUNG -Schluessel C:\pfad\schluessel.json -FotoOrdner "https://drive.google.com/drive/folders/…"
```

**On a locked frame (e.g. PX-110)** — the direct install is blocked, so push the APK first
with the bind-mount method, then configure:

```powershell
.\aktualisieren.ps1 -Geraet KENNUNG      # installs the APK via the bind-mount trick
.\einrichten.ps1 -Geraet KENNUNG -Schluessel C:\pfad\schluessel.json -FotoOrdner "https://drive.google.com/drive/folders/…"
```

Run either script **without `-Geraet`** to list the connected devices and their IDs.

Useful options for `einrichten.ps1`: `-AusUm 21:30`, `-SekundenProBild 30`,
`-NachlaufMinuten 60`, `-UpdateOrdner "…"` (leave empty on locked frames — OTA is
impossible there), `-FrameoPaket net.frameo.frame`. Re-run the script any time to change
settings. See [`config.beispiel.json`](config.beispiel.json) for the config format the
script generates and pushes to the device.

## Updating to a new version

```powershell
.\neue-version.ps1
.\aktualisieren.ps1 -Geraet KENNUNG
```

`aktualisieren.ps1` briefly **bind-mounts** the new APK over a dispensable system app,
restarts `zygote` so the package manager treats it as a system package, installs it
normally, then **restores everything on reboot** (it verifies the system app's SHA-256).
Takes about two minutes. The app keeps its settings and its Device-Owner status across
updates.

## Service menu

**Hold the top-left corner for 5 seconds:** status, Wi-Fi, sync now / check for update,
Android settings, back to Frameo.

## Adapting it to another frame

Most of this lives in the two PowerShell scripts and `app/build.gradle`:

| What | Where | Notes |
|------|-------|-------|
| **Device ID** | `-Geraet` argument | Run a script without it to list devices. |
| **The "cover" system app** (locked frames) | `aktualisieren.ps1 -SystemApp /system/app/…/X.apk` | Default is `HCNDeviceTest` (present on the PX-110). On another frame pick a **dispensable** system app: `adb shell ls /system/app` and `/system/priv-app`, choose a vendor test/demo app, and pass the full path to its `.apk`. The script checks its checksum and restores it, so nothing is lost. |
| **Frameo package** | `-FrameoPaket` (default `net.frameo.frame`) | The stock app to hide; set it to whatever your frame's photo/launcher app is. |
| **Slideshow timing / off time** | `-SekundenProBild`, `-AusUm`, `-NachlaufMinuten` | |
| **App id / package** | `applicationId` in `app/build.gradle` (currently `de.fotorahmen`) | If you change it, also update the component names used in the scripts (`de.fotorahmen/.MainActivity`, `de.fotorahmen/.AdminReceiver`) and in `AndroidManifest.xml`. |
| **SDK levels** | `app/build.gradle` | `minSdk 23` (Android 6), `targetSdk 30`, `compileSdk 36`. |

If `dpm set-device-owner` fails, the usual cause is **an account is signed in on the
frame** — remove it first. Without Device Owner the photos still play, but you lose kiosk
lock, real screen-off and hiding Frameo.

## Google Drive setup (service account)

The frame gets its own **service account** and sees **only** the folder you share with it.

1. Open <https://console.cloud.google.com>, create a project (e.g. `Bilderrahmen`).
2. *APIs & Services → Library →* enable the **Google Drive API**.
3. *IAM & Admin → Service Accounts →* create one (e.g. `rahmen`). No roles needed.
4. Open it → *Keys → Add key → Create new key → JSON*. The file downloads.
5. In Google Drive, share your photos folder with the service account's e-mail
   (`…@….iam.gserviceaccount.com`), role **Viewer**.

**The JSON key is a credential:** keep it on your PC, don't put it in Drive or in this repo.
`einrichten.ps1` reads it locally and embeds only what the app needs into the on-device
`config.json`.

## Signing

Create your own keystore once and keep it forever (every update must be signed with the
**same** key, or Android rejects it):

```powershell
keytool -genkeypair -v -keystore signatur\fotorahmen.jks -alias fotorahmen -keyalg RSA -keysize 2048 -validity 10000
```

Then create `signatur\signatur.properties` with a single line (see
[`signatur.properties.beispiel`](signatur.properties.beispiel)):

```
passwort=YOUR_KEYSTORE_PASSWORD
```

The whole `signatur/` folder is git-ignored. **Back it up** somewhere safe.

## Privacy

Photos are read from your own Drive via the service account (read-only). The only data that
leaves the device for geocoding is a photo's **GPS coordinates**, sent to OpenStreetMap's
Nominatim with a generic User-Agent — no names, no account info, throttled to ≤1 request/s.

## License

MIT — see [LICENSE](LICENSE). Use at your own risk; rooting/modifying a frame can void its
warranty.
