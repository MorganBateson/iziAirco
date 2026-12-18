<p align="center"><img src="res/mipmap-xxxhdpi/iziairco_launcher.png" width="112" alt="iziAirco logo"></p>

# iziAirco — Smart M-Air Alternative für Android | Mitsubishi Heavy Industries WF-RAC

[🇬🇧 English](README.md) · [🇳🇱 Nederlands](README.nl.md) · [🇩🇪 Deutsch](README.de.md) · [🇯🇵 日本語](README.ja.md)

> [!NOTE]
> **🚀 iziAirco wird plattformübergreifend!**
>
> Du suchst eine Smart M-Air-Alternative für Windows oder macOS? Mit iziAirco 0.6.0 planen wir den Wechsel zu Flutter und Dart: lokale Klimaanlagensteuerung für Windows, macOS, iPhone und iPad zusätzlich zu Android. Schnellsteuerung über den Windows-Infobereich und die Mac-Menüleiste ist geplant. [Ankündigung lesen und Interesse anmelden](https://github.com/MorganBateson/iziAirco/discussions/69). Die neuen Plattformversionen sind noch nicht verfügbar.

[![APK herunterladen](https://img.shields.io/badge/Android-Download_APK-1769aa?logo=android&logoColor=white)](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk) [![Website](https://img.shields.io/badge/Website-iziAirco-174d91)](https://iziairco.app/) [![Spenden](https://img.shields.io/badge/GoFundMe-Donate-16834b)](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB)

Eine unabhängige native Android-Testversion zur lokalen Steuerung von Klimaanlagen von Mitsubishi Heavy Industries mit kompatiblen Smart M-Air (WF-RAC) WLAN-Modulen. Home Assistant ist nicht erforderlich.

**[Aktuelle Android-APK herunterladen](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk)**

**Upgrade von 0.4.13 oder älter.** Version 0.5.0 verwendet ein neues Signaturzertifikat. Android kann diese Version nicht über eine ältere, mit dem bisherigen Zertifikat signierte APK installieren. Notiere benötigte Angaben vor der Deinstallation. Bei einer Neuinstallation gehen lokal gespeicherte Klimageräte, Sensorverknüpfungen und Einstellungen verloren.


**Letzte stabile Version:** [0.5.1](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.1) · **Experimentelle Testversion:** [0.5.2 RC11](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11). Die Daikin-Unterstützung befindet sich in der Testphase; die Kompatibilität einzelner WLAN-Adapter und Modelle ist nicht garantiert. Mitsubishi Heavy Industries WF-RAC bleibt die primär unterstützte Plattform.

**Nächste Android-Version:** 0.5.3 ist in Vorbereitung und noch nicht veröffentlicht.

## Öffentliche Roadmap

| | |
|---|---|
| Mitsubishi Heavy Industries — compatible WF-RAC | Jetzt verfügbar |
| Android | Jetzt verfügbar |
| TP-Link Tapo H100 / T310 | Jetzt verfügbar |
| Android tablet | Tablet-Optimierung im Test |
| iPhone / iPad | Geplant |
| Windows / macOS | Geplant |
| Daikin BRP069B4x — local Wi-Fi | [In der Testphase](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11) |
| Gree | Wird geprüft — zukünftige Tests |

[Öffentliche Roadmap](https://iziairco.app/de/#roadmap) · [Interesse an zukünftigen Betatests anmelden](mailto:hagipro@gmail.com?subject=iziAirco%20future%20beta%20testing) · [Wissenscenter](https://iziairco.app/de/knowledge/)


## Roadmap — Desktop-Apps (geplant)

Die Integration in den Windows-Infobereich und die macOS-Menüleiste ist geplant: kompakte Live-Übersicht, Schnellsteuerung und skalierbares Bedienfenster. Der geplante Wechsel zu Flutter und Dart mit 0.6.0 soll eine gemeinsame Codebasis mit plattformspezifischer Integration ermöglichen. Lokale Steuerung ohne Cloud bleibt das Ziel. Ein Veröffentlichungstermin steht noch nicht fest.

## Roadmap — Android-Tablet-Optimierung (in der Testphase)

Die Release Candidates enthalten adaptive Tablet-Layouts mit Geräteliste und Bedienfeld nebeneinander auf breiten Bildschirmen. Weitere Tests für Geräte, Ausrichtungen und Fenstergrößen laufen. Design und bestehende Funktionen sollen erhalten bleiben; eine stabile Veröffentlichung ist noch nicht angekündigt.

## Roadmap — iPhone und iPad (geplant)

iPhone und iPad sind Teil der geplanten Flutter/Dart-Migration. Ziel sind weiterhin lokale WF-RAC-Kernfunktionen, Gerätesuche, Übersetzungen und Diagnostik, abhängig von Plattformfunktionen und Gerätetests. Vertriebswege und Store-Freigaben werden noch geprüft. Ein Veröffentlichungstermin steht noch nicht fest; Betatester sind willkommen.

## Funktionen

Lokale WLAN-Steuerung, Gerätesuche oder manuelle IPv4-Konfiguration, Ein-/Ausschalten, Betriebsarten, Temperatur, Lüfter und Luftstrom. Die verfügbaren Funktionen hängen vom Modul und der Firmware ab. Sensorwerte werden angezeigt, sofern das Modul sie liefert. Verbindungsprotokolle können exportiert werden. Übersetzungen sind willkommen: [Übersetzungsanleitung](TRANSLATING.md).

## Einrichtung

1. `iziAirco.apk` herunterladen und installieren. Android kann eine Berechtigung zur Installation aus der verwendeten App verlangen.
2. Verbinde dein Smartphone mit demselben WLAN wie die Klimaanlage und öffne iziAirco. Bei einer Neuinstallation ist die Liste leer.
3. Wähle **Klimaanlage hinzufügen** und gib dem Gerät einen Namen. Suche im Heim-WLAN nach dem Modul oder gib dessen lokale IPv4-Adresse aus dem Router ein.
4. Speichere, um die Verbindung zu prüfen und die Klimaanlage hinzuzufügen. Wiederhole dies für jedes weitere Gerät. Scrolle auf der Startseite, um weitere Geräte anzuzeigen.
5. Öffne eine Karte und wähle **Klimaanlage verwalten**, um den Namen oder die Adresse zu ändern oder das Gerät zu entfernen. Beim Update bleiben gekoppelte Geräte und ihre jeweiligen Einstellungen erhalten.

## Kompatibilität

Die App verwendet die lokale WF-RAC-Schnittstelle. Ältere Module benötigen möglicherweise einen freien lokalen Steuerungsplatz. Bei einer ausdrücklichen Ablehnung kann sich die App mit dem passenden Firmwareprotokoll anmelden und den Befehl einmal wiederholen. Fehlerdetails enthalten Schritt, Antwortcode und gemeldete Firmware. Befehle werden nur an private IPv4-Adressen gesendet. Bei HTTPS merkt sich die App das erste TLS-Zertifikat; ältere Module können HTTP verwenden. Reichweite und Kompatibilität hängen vom Heimnetz, Modul und Firmware ab. Die Testversion bietet keine Google-Home-Kontoverknüpfung.

## Version und Quellcode

Die Versionsnummer bezeichnet den installierten Build. Veröffentlichte Versionen und Versionshinweise finden sich unter [GitHub Releases](https://github.com/MorganBateson/iziAirco/releases).

## Verbindungsprotokoll

Am unteren Rand der Gerätesteuerung das Verbindungsprotokoll herunterladen. Android speichert es unter Downloads. Es enthält die letzten 480 Ereignisse je Karte seit Version 0.3, einschließlich Befehlswerten, Statusbestätigungen, HTTP- und Gerätecodes, Protokollen und Firmwareversionen. Laut Dokumentation enthält der Export keine IP- oder MAC-Adressen, Konto-IDs, Zugangsdaten oder rohen Netzwerkdaten. Tapo-Einträge enthalten relevante Verbindungsschritte und Fehlercodes. In den Einstellungen können alle Protokolle gelöscht oder ein E-Mail-Entwurf mit Anhang geöffnet werden. Die App versendet die Datei nicht selbst.

## Kompilieren

Erforderlich: JDK, Android SDK Platform 35, Android SDK Build Tools 35.0.0, Bash und zip. Im Repository-Hauptverzeichnis ausführen:

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export ANDROID_BUILD_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
./build.sh
```

Die APK liegt unter `out/iziAirco.apk`. Das Skript erzeugt lokal einen Testsignaturschlüssel mit zufälligem Passwort; beide liegen im ignorierten Ordner `out/`. Für einen eigenen PKCS#12-Schlüssel `AIRCO_SIGNING_KEY` und `AIRCO_KEY_PASSWORD` setzen; Alias `airco` verwenden. Der Schlüssel der angebotenen APK ist nicht im Repository enthalten. Eine selbst erstellte APK mit anderem Schlüssel erfordert eine Neuinstallation.

## Tests

Die APK-Signatur wurde validiert. Mit einem simulierten Modul wurden Status, beide Befehlsformate, Ein-/Ausschalten, drei Betriebsarten, alle Lüfterstufen, Temperaturgrenzen und ein abgelehnter Befehl getestet.

## Referenzen

[WF-RAC-Modulreferenz](https://github.com/blues-sechseck/Mitsubishi-WF-RAC-Integration/blob/main/docs/wf-rac-module-reference.md). Temperaturumrechnungstabellen stammen aus pywfrac 0.1.21; siehe [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt).

## Einen guten Zweck unterstützen

Weitere Informationen und Spenden über die [GoFundMe-Kampagne](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB).

Entwickelt von Morgan Bateson. Unabhängiges Projekt ohne Verbindung zu Mitsubishi Heavy Industries.
