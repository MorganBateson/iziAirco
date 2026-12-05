# Ontwikkelagenda iziAirco

Controleer deze agenda bij elke ontwikkelopdracht. Bewaar de vaste ID’s en werk de status bij op basis van uitgevoerde tests, gebruikersgoedkeuring en daadwerkelijke publicatie. De [changelog](CHANGELOG.md) beschrijft wijzigingen per versie.

| ID | Onderwerp | Prioriteit | Status | Versie |
| --- | --- | --- | --- | --- |
| IZ-001 | Automatisch IP-herstel | Absolute voorrang | Wacht op praktijktest | 0.4.13 |
| IZ-002 | Automatische app-updates | Hoog | Wacht op praktijktest | 0.4.13 |
| IZ-003 | Demo-airco | Hoog | Gepland | — |
| IZ-004 | Tijdschema’s | Hoog | Gepland | — |
| IZ-005 | Uitstel van geplande acties bij onbereikbaarheid | Hoog | Gepland | — |
| IZ-006 | Handmatige acties boven geplande acties | Hoog | Gepland | — |
| IZ-007 | Zichtbare netwerk- en bereikbaarheidsstatus | Hoog | Gepland | — |
| IZ-008 | Uitgebreidere verbindingslogs | Hoog | Wacht op praktijktest | 0.4.13 |
| IZ-009 | 3D Auto | Ondersteuning onderzoeken en implementeren | Wacht op praktijktest | 0.4.13 |
| IZ-010 | Zelfstandige fake-WF-RAC-testmodule | Hoog | Gepland | — |

- **IZ-001.** Herstel een opgeslagen adres via lokale detectie, gevolgd door identiteits- en certificaatcontrole. Een Android-emulator met nagebootste mDNS-kandidaat bevestigde de nieuwe adresopslag en het behoud van de gekoppelde unit en sensorverwijzing. Praktijktest op wifi met een echte DHCP-adreswijziging en meerdere gekoppelde modules.
- **IZ-002.** De app controleert officiële stabiele GitHub Releases. De openbare repository gebruikt op dit moment de downloadbranch en heeft geen stabiele Release. Bij een goedgekeurde publicatie hoort een stabiele Release met één officiële APK. Getest met gesimuleerde releasemetadata en downloads, plus APK-validatie en het echte Android-installatiescherm op de emulator. Later en annuleren zijn gecontroleerd. Een geslaagde installatie van een lokale testupdate behield de koppelingen en ruimde de APK bij de volgende start op. Controleer de installatieprocedure op een Pixel.
- **IZ-008.** Export omvat apparaatmetadata, lokale netwerkcontext bij aanvragen, processtatistieken en herstelgebeurtenissen. Getest op herstelgebeurtenissen in het log, 429, gecombineerde wachtrijen, logbegrenzing en afwezigheid van netwerkidentiteiten in de nieuwe meldingen. Vergelijk bij de praktijktest een export vóór en na een IP-wijziging.
- **IZ-009.** Geverifieerde ondersteuning berust op een actieve 3D Auto-terugmelding die de app tijdens een gewone statusaanvraag ontvangt. In de emulator is aan, uit en het beëindigen met een handmatige richting bevestigd op een nagebootste ondersteunde module. Controleer een ondersteunde airco met de fysieke afstandsbediening en probeer daarna beide bedieningstoestanden in iziAirco.

**Stille buitenunit.** Geblokkeerd door ontbrekend bewijs voor een veilige detectie per installatie. Zie de [WF-RAC-notitie](docs/wf-rac-communications.md).
