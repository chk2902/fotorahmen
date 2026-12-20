# Baut die nächste Version nach ausgabe\. Aufspielen danach mit aktualisieren.ps1 (USB).
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$nr = [int](Get-Content version.txt)
if (Test-Path "ausgabe\fotorahmen-$nr.apk") { $nr++ }
& .\gradlew.bat --console=plain -q "-Pvc=$nr" testDebugUnitTest assembleRelease
if ($LASTEXITCODE) { throw 'Bau fehlgeschlagen, Versionsnummer bleibt unveraendert.' }
New-Item -ItemType Directory -Force ausgabe | Out-Null
Copy-Item app\build\outputs\apk\release\app-release.apk "ausgabe\fotorahmen-$nr.apk"
Set-Content version.txt $nr
Write-Host "Gebaut: $PSScriptRoot\ausgabe\fotorahmen-$nr.apk"
Write-Host "Aufspielen:  .\aktualisieren.ps1 -Geraet KENNUNG"
