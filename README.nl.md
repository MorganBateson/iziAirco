<p align="center"><img src="res/mipmap-xxxhdpi/iziairco_launcher.png" width="112" alt="iziAirco logo"></p>

# iziAirco — Smart M-Air alternatief voor Android | Mitsubishi Heavy Industries WF-RAC

[🇬🇧 English](README.md) · [🇳🇱 Nederlands](README.nl.md) · [🇩🇪 Deutsch](README.de.md) · [🇯🇵 日本語](README.ja.md)

> [!NOTE]
> **🚀 iziAirco wordt platformonafhankelijk!**
>
> Zoek je een Smart M-Air-alternatief voor Windows of macOS? Met iziAirco 0.6.0 plannen we een migratie naar Flutter en Dart, voor lokale aircobediening op Windows, macOS, iPhone en iPad naast Android. Snelbediening via het Windows-systeemvak en de Mac-menubalk staat op de planning. [Lees de aankondiging en meld je interesse](https://github.com/MorganBateson/iziAirco/discussions/69). De nieuwe platformversies zijn nog niet beschikbaar.

[![Download APK](https://img.shields.io/badge/Android-Download_APK-1769aa?logo=android&logoColor=white)](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk) [![Website](https://img.shields.io/badge/Website-iziAirco-174d91)](https://iziairco.app/) [![Doneren](https://img.shields.io/badge/GoFundMe-Donate-16834b)](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB)

**[Download de nieuwste Android-APK](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk)**

Een native Android-proefversie voor Mitsubishi Heavy Industries-airco’s met compatibele Smart M-Air-wifimodules.

Hulp met vertalingen is welkom. Zie de [vertaalhandleiding](TRANSLATING.md).

**Upgraden vanaf 0.4.13 of ouder.** Versie 0.5.0 gebruikt een nieuw ondertekeningscertificaat. Android kan deze versie niet over een oudere APK met het vorige certificaat installeren. Noteer de gegevens die je wilt bewaren voordat je de app verwijdert. Bij een schone installatie gaan lokaal opgeslagen airco’s, sensorkoppelingen en instellingen verloren.


**Laatste stabiele release:** [0.5.1](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.1) · **Experimentele testversie:** [0.5.2 RC11](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11). Daikin-ondersteuning is in testfase; compatibiliteit met afzonderlijke wifi-adapters en modellen is niet gegarandeerd. Mitsubishi Heavy Industries WF-RAC blijft het primaire ondersteunde platform.

**Volgende Android-release:** 0.5.3 is in voorbereiding en nog niet gepubliceerd.

## Publieke roadmap

| | |
|---|---|
| Mitsubishi Heavy Industries — compatible WF-RAC | Nu beschikbaar |
| Android | Nu beschikbaar |
| TP-Link Tapo H100 / T310 | Nu beschikbaar |
| Android tablet | Tabletoptimalisatie in testfase |
| iPhone / iPad | Gepland |
| Windows / macOS | Gepland |
| Daikin BRP069B4x — local Wi-Fi | [In testfase](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11) |
| Gree | In onderzoek — toekomstige tests |

[Publieke roadmap](https://iziairco.app/nl/#roadmap) · [Meld interesse in toekomstige bètatests](mailto:hagipro@gmail.com?subject=iziAirco%20future%20beta%20testing) · [Kennisbank](https://iziairco.app/nl/knowledge/)


## Roadmap — desktopapps (gepland)

Integratie met het Windows-systeemvak en de macOS-menubalk staat op de planning, met een compact actueel overzicht, snelbediening en een schaalbaar volledig bedieningsvenster. De geplande migratie naar Flutter en Dart in 0.6.0 biedt een gedeelde multiplatformcodebasis met platformspecifieke integratie waar nodig. Lokale bediening zonder cloud blijft het uitgangspunt. Er is nog geen releasedatum.

## Roadmap — Android-tabletoptimalisatie (in testfase)

De release candidates bevatten adaptieve tabletlayouts, met een airco-overzicht naast het bedieningspaneel op brede schermen. Verdere tests op apparaten, schermoriëntaties en vensterformaten lopen nog. Behoud van de huisstijl en bestaande functionaliteit blijft het uitgangspunt; een stabiele release is nog niet aangekondigd.

## Roadmap — iPhone en iPad (gepland)

iPhone en iPad maken deel uit van de geplande Flutter/Dart-migratie. We streven naar behoud van lokale WF-RAC-kernbediening, apparaatdetectie, vertalingen en diagnostiek, afhankelijk van platformmogelijkheden en praktijktests. Distributie en eventuele storegoedkeuring worden nog onderzocht. Er is nog geen releasedatum; bètatesters zijn welkom.

## In gebruik nemen

1. Open en installeer `iziAirco.apk` op Android. Android kan om toestemming vragen om vanuit de app te installeren waarin je het bestand hebt geopend.
2. Verbind je telefoon met hetzelfde wifinetwerk als de airco en open iziAirco. Bij een nieuwe installatie is de lijst leeg.
3. Kies **Airco toevoegen** en geef de airco een naam. Gebruik **Zoek op thuiswifi** om een gevonden module te kiezen, of vul het lokale IPv4-adres uit je router in.
4. Bewaar om de verbinding te controleren en de airco toe te voegen. Herhaal dit voor iedere airco die je wilt bedienen. Scrol op het hoofdscherm om meer airco’s te zien.
5. Open een kaart en kies **Airco beheren** om de naam of het adres te wijzigen of die airco te verwijderen. Bij een update van een oudere versie blijven je gekoppelde airco’s en hun instellingen behouden.

De app gebruikt de lokale WF-RAC-interface. Oudere modules kunnen bij de eerste opdracht een vrije lokale bedieningsplek nodig hebben. Bij een expliciete weigering kan de app zich volgens het passende firmwareprotocol aanmelden en de opdracht eenmaal opnieuw versturen. De foutdetails vermelden de stap, antwoordcode en gemelde firmware. Sensorwaarden verschijnen als de module ze levert. De app stuurt alleen opdrachten via privé-IPv4-adressen, onthoudt het eerste TLS-certificaat bij HTTPS en ondersteunt HTTP voor oudere modules. Bereik en compatibiliteit hangen af van je thuisnetwerk, wifimodule en firmware. De proefversie heeft geen Google Home-accountkoppeling.

## Versie en broncode

Het versienummer geeft de geïnstalleerde build aan. Zie [GitHub Releases](https://github.com/MorganBateson/iziAirco/releases) voor gepubliceerde versies en release-informatie.

## Verbindingslog

Tik onderaan het bedieningsscherm van een airco op **Download verbindingslog**. Android slaat het tekstbestand op in **Downloads**. Het bevat de laatste 480 gebeurtenissen voor die aircokaart vanaf versie 0.3, waaronder opdrachtwaarden, statusbevestigingen, HTTP- en aircocodes, protocollen en gemelde firmwareversies. Het exportbestand bevat geen IP-adressen, MAC-adressen, account-ID’s, inloggegevens of ruwe netwerkberichten. Tapo-meldingen vermelden relevante verbindingsstappen en foutcodes. In **Instellingen** kun je alle verbindingslogs wissen of een e-mailconcept met een logbijlage openen. De app verstuurt het bestand niet.

## Bouwen

Vereist JDK, Android SDK Platform 35, Android SDK Build Tools 35.0.0, Bash en zip. Voer op een machine met die SDK het volgende uit vanuit deze map.

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export ANDROID_BUILD_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
./build.sh
```

De APK staat in `out/iziAirco.apk`. Het script maakt lokaal een testsleutel met een willekeurig wachtwoord aan en bewaart beide in de genegeerde map `out/`. Geef bij gebruik van je eigen PKCS#12-sleutel `AIRCO_SIGNING_KEY` en `AIRCO_KEY_PASSWORD` op. Gebruik alias `airco`. De sleutel van de aangeboden APK zit buiten deze broncode. Een zelfgebouwde APK met een andere sleutel vereist een verse installatie.

## Controle

De APK-handtekening is gevalideerd. Met een gesimuleerde module zijn status, beide versies van het opdrachtformaat, inschakelen, uitschakelen, de drie modi, alle ventilatorstanden, de temperatuurgrenzen en een geweigerde opdracht getest.

Het protocol is beschreven in de [WF-RAC-module-referentie](https://github.com/blues-sechseck/Mitsubishi-WF-RAC-Integration/blob/main/docs/wf-rac-module-reference.md). De temperatuurconversietabellen komen uit pywfrac 0.1.21. De licentie staat in `THIRD-PARTY-NOTICES.txt`.

## Steun een goed doel

Bezoek de [GoFundMe-campagne](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB) voor meer informatie of om te doneren.

Ontwikkeld door Morgan Bateson. Onafhankelijk project, niet verbonden aan Mitsubishi Heavy Industries.
