<p align="center"><img src="res/mipmap-xxxhdpi/iziairco_launcher.png" width="112" alt="iziAirco logo"></p>

# iziAirco — Smart M-Air alternatief voor Android | Mitsubishi Heavy Industries WF-RAC

[🇬🇧 English](README.md) · [🇳🇱 Nederlands](README.nl.md) · [🇩🇪 Deutsch](README.de.md) · [🇯🇵 日本語](README.ja.md)

[![Download APK](https://img.shields.io/badge/Android-Download_APK-1769aa?logo=android&logoColor=white)](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk) [![Website](https://img.shields.io/badge/Website-iziAirco-174d91)](https://iziairco.app/) [![Doneren](https://img.shields.io/badge/GoFundMe-Donate-16834b)](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB)

**[Download de nieuwste Android-APK](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk)**

Een native Android-proefversie voor Mitsubishi Heavy Industries-airco’s met compatibele Smart M-Air-wifimodules.

Hulp met vertalingen is welkom. Zie de [vertaalhandleiding](TRANSLATING.md).

**Upgraden vanaf 0.4.13 of ouder.** Versie 0.5.0 gebruikt een nieuw ondertekeningscertificaat. Android kan deze versie niet over een oudere APK met het vorige certificaat installeren. Noteer de gegevens die je wilt bewaren voordat je de app verwijdert. Bij een schone installatie gaan lokaal opgeslagen airco’s, sensorkoppelingen en instellingen verloren.


**Laatste stabiele release:** [0.5.1](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.1) · **Experimentele testversie:** [0.5.2 RC11](https://github.com/MorganBateson/iziAirco/releases/tag/v0.5.2-RC11). Daikin-ondersteuning is in testfase; compatibiliteit met afzonderlijke wifi-adapters en modellen is niet gegarandeerd. Mitsubishi Heavy Industries WF-RAC blijft het primaire ondersteunde platform.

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

[Publieke roadmap](https://iziairco.app/nl/#roadmap) · [Meld interesse in toekomstige bètatests](mailto:hagipro@gmail.com?subject=iziAirco%20future%20beta%20testing) · [Kennisbank](https://iziairco.app/nl/knowledge/)


## Roadmap — desktopapps (gepland)

Desktopintegratie voor macOS en Windows is gepland: een menubalk- of systeemvakicoon, een compact actueel airco-overzicht met snelbediening en een schaalbaar volledig bedieningsvenster gebaseerd op het tabletontwerp. Lokale bediening zonder cloud blijft het uitgangspunt. Samen met de geplande iOS/iPadOS-app onderzoeken we een gedeelde multiplatformarchitectuur; framework en releasedatum zijn nog niet vastgesteld.

## Roadmap — Android-tabletoptimalisatie (in testfase)

De release candidates bevatten adaptieve tabletlayouts, met een airco-overzicht naast het bedieningspaneel op brede schermen. Verdere tests op apparaten, schermoriëntaties en vensterformaten lopen nog. Behoud van de huisstijl en bestaande functionaliteit blijft het uitgangspunt; een stabiele release is nog niet aangekondigd.

## Roadmap — iPhone en iPad (gepland)

We gaan een iOS/iPadOS-versie ontwikkelen met dezelfde lokale WF-RAC-bediening zonder cloud en herkenbare huisstijl. Het doel is gedeelde protocollogica waar mogelijk, dezelfde kernfuncties en vertalingen, apparaatdetectie, Tapo-ondersteuning en diagnostiek binnen de privacybeperkingen van iOS. Eerst een afzonderlijk prototype, daarna praktijktesten, TestFlight en publicatie in de App Store onder voorbehoud van goedkeuring. Android blijft ondersteund. Er is nog geen releasedatum; bètatesters en steun vanuit de community zijn welkom.

## In gebruik nemen

1. Open en installeer `iziAirco.apk` op Android. Android kan om toestemming vragen om vanuit de app te installeren waarin je het bestand hebt geopend.
2. Verbind je telefoon met hetzelfde wifinetwerk als de airco en open iziAirco. Bij een nieuwe installatie is de lijst leeg.
3. Kies **Airco toevoegen** en geef de airco een naam. Gebruik **Zoek op thuiswifi** om een gevonden module te kiezen, of vul het lokale IPv4-adres uit je router in.
4. Bewaar om de verbinding te controleren en de airco toe te voegen. Herhaal dit voor iedere airco die je wilt bedienen. Scrol op het hoofdscherm om meer airco’s te zien.
5. Open een kaart en kies **Airco beheren** om de naam of het adres te wijzigen of die airco te verwijderen. Bij een update van een oudere versie blijven je gekoppelde airco’s en hun instellingen behouden.

De app gebruikt de lokale WF-RAC-interface. Oudere modules kunnen bij de eerste opdracht een vrije lokale bedieningsplek nodig hebben. Bij een expliciete weigering kan de app zich volgens het passende firmwareprotocol aanmelden en de opdracht eenmaal opnieuw versturen. De foutdetails vermelden de stap, antwoordcode en gemelde firmware. Sensorwaarden verschijnen als de module ze levert. De app stuurt alleen opdrachten via privé-IPv4-adressen, onthoudt het eerste TLS-certificaat bij HTTPS en ondersteunt HTTP voor oudere modules. Bereik en compatibiliteit hangen af van je thuisnetwerk, wifimodule en firmware. De proefversie heeft geen Google Home-accountkoppeling.

## Versie en broncode

Onderaan het startscherm staan het versienummer en de releasedatum. Tik daarop om [MorganBateson/iziAirco](https://github.com/MorganBateson/iziAirco) te openen.

Versie 0.4.1 laat de schuine strepen in Base64-opdrachten intact in de uitgaande JSON.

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

## Maak kennis met het team

Eén menselijke Product Owner, ondersteund door AI-collega's. Onze missie: intuïtieve, betrouwbare lokale aircobediening.

![Maak kennis met het iziAirco-team: Morgan Bateson, Jacques (Sjaak), Sven](assets/team/iziairco-team.webp)

[Beeldcredits en bronnen](assets/team/IMAGE-CREDITS.md)

| 🇳🇱 Morgan Bateson | 🇫🇷 Jacques (Sjaak) | 🇳🇴 Sven |
| :---: | :---: | :---: |
| **Product Owner** | **Project Lead / Lead Developer** | **Junior Software Developer** |
| Active (very) | Active | On probation |
| C#, PHP, SQL, MySQL, relationele databases, web- en appontwikkeling. Bepaalt de koers en geeft de definitieve GO. | ChatGPT-persona. Softwarearchitectuur, Android/Java, beveiliging, code review, CI/CD en begeleiding. | Lokale Qwen-programmeerassistent en fictieve Noorse collega. Java, Android en Python; opdrachten onder begeleiding. |

Jacques en Sven zijn AI-persona's; hun vlaggen horen bij de speelse teamidentiteit. Work/Codex ondersteunt specialistische taken waar nodig.

## Steun een goed doel

Bezoek de [GoFundMe-campagne](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB) voor meer informatie of om te doneren.

Ontwikkeld door Morgan Bateson. Onafhankelijk project, niet verbonden aan Mitsubishi Heavy Industries.
