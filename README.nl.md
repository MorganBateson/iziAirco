<p align="center"><img src="res/mipmap-xxxhdpi/iziairco_launcher.png" width="112" alt="iziAirco logo"></p>

# iziAirco — Smart M-Air alternatief voor Android | Mitsubishi Heavy Industries WF-RAC

[🇬🇧 English](README.md) · [🇳🇱 Nederlands](README.nl.md) · [🇩🇪 Deutsch](README.de.md) · [🇯🇵 日本語](README.ja.md)

[![Download APK](https://img.shields.io/badge/Android-Download_APK-1769aa?logo=android&logoColor=white)](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk) [![Website](https://img.shields.io/badge/Website-iziAirco-174d91)](https://morganbateson.github.io/iziAirco/) [![Doneren](https://img.shields.io/badge/GoFundMe-Donate-16834b)](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB)

Local Android control for Mitsubishi Heavy Industries air conditioners with compatible Smart M-Air (WF-RAC) Wi-Fi modules.

**[Download the latest Android APK](https://raw.githubusercontent.com/MorganBateson/iziAirco/downloads/iziAirco.apk)** · Version 0.4.6

Een native Android-proefversie voor maximaal drie Mitsubishi Heavy Industries-airco’s met compatibele Smart M-Air-wifimodules.

Contributions to translations are welcome. See the [translation guide](TRANSLATING.md).

## In gebruik nemen

1. Open en installeer `iziAirco.apk` op Android. Android kan om toestemming vragen om vanuit de app te installeren waarin je het bestand hebt geopend.
2. Open **iziAirco**. De kaarten starten als demo. Er wordt dan geen airco aangestuurd.
3. Verbind de telefoon met je thuiswifi. Kies **Airco’s koppelen → Keuken**. Gebruik **Zoek op thuiswifi** of vul het lokale IPv4-adres in dat je in je router ziet. De automatisch gevonden lijst toont het IP-adres en de module-ID. De kamernaam kun je zelf wijzigen.
4. Sla op en wacht op de actuele status. Test op één airco of een wijziging van de ventilatorstand doorkomt. Koppel daarna de andere twee.

De app gebruikt de lokale WF-RAC-interface. Oudere modules kunnen bij de eerste opdracht een vrije lokale bedieningsplek nodig hebben. Bij een expliciete weigering kan de app zich volgens het passende firmwareprotocol aanmelden en de opdracht eenmaal opnieuw versturen. De foutdetails vermelden de stap, antwoordcode en gemelde firmware. Sensorwaarden verschijnen als de module ze levert. De app stuurt alleen opdrachten via privé-IPv4-adressen, onthoudt het eerste TLS-certificaat bij HTTPS en ondersteunt HTTP voor oudere modules. Bereik en compatibiliteit hangen af van je thuisnetwerk, wifimodule en firmware. De proefversie heeft geen Google Home-accountkoppeling.

## Versie en broncode

Onderaan het startscherm staan het versienummer en de releasedatum. Tik daarop om [MorganBateson/iziAirco](https://github.com/MorganBateson/iziAirco) te openen.

Versie 0.4.1 laat de schuine strepen in Base64-opdrachten intact in de uitgaande JSON. [AirLAN beschrijft](https://github.com/erdtsieck/airlan#development) dat WF-RAC-modules verzoeken met een escape voor een schuine streep kunnen weigeren.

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

De APK-handtekening is gevalideerd. Met een gesimuleerde module zijn status, beide versies van het opdrachtformaat, inschakelen, uitschakelen, de drie modi, alle ventilatorstanden, de temperatuurgrenzen en een geweigerde opdracht getest. Het draaien van de app op de Pixel van de gebruiker en de verbinding met diens echte airco’s moeten nog worden gecontroleerd.

Het protocol is beschreven in de [WF-RAC-module-referentie](https://github.com/blues-sechseck/Mitsubishi-WF-RAC-Integration/blob/main/docs/wf-rac-module-reference.md). De temperatuurconversietabellen komen uit pywfrac 0.1.21. De licentie staat in `THIRD-PARTY-NOTICES.txt`.

## Steun een goed doel

Bezoek de [GoFundMe-campagne](https://www.gofundme.com/f/iziairco-raising-funds-for-charity?lang=en_GB) voor meer informatie of om te doneren.

Ontwikkeld door Morgan Bateson. Onafhankelijk project, niet verbonden aan Mitsubishi Heavy Industries.
