# Spraakie in Google Play: stappenplan en antwoorden

Alles wat je in de Play Console moet invullen, met de antwoorden voor Spraakie. Teksten om te kopiëren staan in
de `.txt`-bestanden in deze map; afbeeldingen in `graphics/`.

> **Eerst:** vul je contactadres in met `./tools/set-contact-email.sh jouwadres@gmail.com` (vanuit de hoofdmap van
> de repository). Dat zet het adres in de app (`gradle.properties`), in het privacybeleid (`docs/`) en hieronder.
> Bouw daarna de app opnieuw.

## 1. Account en app aanmaken
1. Maak een ontwikkelaarsaccount op <https://play.google.com/console> (eenmalig 25 dollar, identiteitscontrole).
2. **Alle apps → App maken.**
   - App-naam: `Spraakie: spraak naar tekst`
   - Standaardtaal: Nederlands (nl-NL)
   - App of game: App · Gratis of betaald: Gratis
   - Bevestig de verklaringen (ontwikkelaarsbeleid, Amerikaanse exportwetgeving).

## 2. App-ondertekening (vóór de eerste upload beslissen)
Advies: **gebruik je eigen sleutel** (`spraakie-release.jks`). Dan kunnen de GitHub-versie en de Play-versie over
elkaar heen worden geïnstalleerd en houden gebruikers hun notities als ze overstappen.

1. Ga naar **Testen en releasen → App-integriteit → Play App Signing** (bij de eerste release kom je dit vanzelf tegen).
2. Kies **Een andere sleutel gebruiken → Sleutel exporteren en uploaden vanuit Java-keystore**.
3. Download het hulpprogramma `pepk.jar` en de versleutelingssleutel die de console aanbiedt, en voer de opdracht uit
   die de console toont, met deze gegevens:
   - keystore: `spraakie-release.jks`
   - alias: `spraakie`
   - wachtwoorden: staan in `keystore.properties`
4. Upload het zip-bestand dat daaruit komt.

Kies je toch voor een sleutel van Google, dan wordt `spraakie-release.jks` je uploadsleutel. Alles werkt dan ook,
maar GitHub- en Play-versies zijn dan niet uitwisselbaar.

## 3. Winkelvermelding (Groei → Winkelvermelding → Standaard)
| Veld | Waarde |
|---|---|
| App-naam (max. 30) | `Spraakie: spraak naar tekst` |
| Korte beschrijving (max. 80) | `short-nl.txt` |
| Volledige beschrijving (max. 4000) | `full-nl.txt` |
| App-pictogram | `graphics/icon-512.png` |
| Feature graphic | `graphics/feature-1024x500.png` |
| Screenshots telefoon (2–8) | `graphics/phone-*.png` (1080×2160) |

Voeg via **Vertalingen beheren** ook Engels (en-US) toe met `short-en.txt` en `full-en.txt` (dezelfde afbeeldingen).

**Winkelinstellingen:** categorie *Productiviteit*; tags bijvoorbeeld *Notities*, *Spraak naar tekst*, *Productiviteit*.
**Contactgegevens:** e-mail `Igor.burger@gmail.com`; website `https://iburgerogt013.github.io/Spraakie/`.

## 4. App-content (Beleid → App-content)
| Onderdeel | Antwoord |
|---|---|
| Privacybeleid | `https://iburgerogt013.github.io/Spraakie/privacy/` (zie stap 6: GitHub Pages aanzetten) |
| Advertenties | Nee, mijn app bevat geen advertenties |
| App-toegang | Alle functionaliteit is beschikbaar zonder speciale toegang |
| Contentclassificatie | Zie hieronder |
| Doelgroep | Alleen **18 jaar en ouder**; de app is niet aantrekkelijk voor kinderen |
| Nieuws-app | Nee |
| Gezondheids-apps | Nee (geen gezondheidsfuncties) |
| Financiële functies | Geen |
| Overheids-app | Nee |
| Gegevensveiligheid | Zie hieronder |

### Gegevensveiligheid
- *Verzamelt of deelt je app een van de vereiste typen gebruikersgegevens?* → **Nee.**
  Toelichting voor jezelf: opnames, transcripties en samenvattingen worden alleen op het toestel verwerkt. Volgens
  Google telt verwerking die alleen op het toestel plaatsvindt niet als "verzamelen". Bij het downloaden van een
  model gaan er geen gebruikersgegevens mee. Een melding over AI-tekst verstuurt de gebruiker zelf vanuit de eigen
  e-mailapp.
- Daarna vraagt de console niets meer over versleuteling of verwijderen (geen account, geen verzamelde gegevens).

### Contentclassificatie (IARC-vragenlijst)
- E-mailadres: `Igor.burger@gmail.com` · Categorie: **Alle overige app-typen** (hulpprogramma/productiviteit).
- Geweld, angst, seksualiteit, grof taalgebruik, drugs, gokken: **Nee**.
- Kunnen gebruikers met elkaar communiceren of content delen in de app? **Nee** (alleen delen via Android).
- Deelt de app de locatie? **Nee** · Digitale aankopen? **Nee** · Onbeperkte toegang tot internet/webbrowser? **Nee**.
- Bevat de app door AI gegenereerde content? Als de vragenlijst dit vraagt: **Ja, samenvattingen van tekst van de
  gebruiker; gebruikers kunnen die in de app melden.**

## 5. Testen en uitbrengen
1. **Testen → Interne tests:** maak een release, upload `Spraakie-1.1.1.aab`, plak `release-notes-nl.txt` en
   installeer de app zelf via de testlink.
2. **Testen → Gesloten tests** (nieuw persoonlijk account): maak een track, voeg minstens **12 testers** toe (e-maillijst
   of Google Groep) en publiceer. Testers moeten de uitnodigingslink openen, "Tester worden" kiezen en de app uit
   Play installeren. Ze moeten **14 dagen** ingeschreven blijven. Vraag ze de app in die periode echt te gebruiken en
   feedback te geven; Google kijkt daarnaar.
3. Daarna: **Productietoegang aanvragen** (vragen over je test beantwoorden), dan een productierelease maken en
   indienen voor beoordeling.
4. Elke nieuwe upload heeft een hoger `versionCode` nodig (in `app/build.gradle.kts`).

### Uitnodiging voor testers (om te versturen)
> Hoi! Ik breng mijn app Spraakie uit in Google Play: spraak naar tekst en samenvattingen, volledig op je telefoon.
> Google vraagt eerst een test van 14 dagen met minstens 12 mensen. Doe je mee?
> 1. Open deze link op je Android-telefoon: [testlink]
> 2. Tik op "Tester worden" en installeer Spraakie uit Google Play.
> 3. Laat de app 14 dagen staan en probeer hem een paar keer (een memo inspreken is genoeg). Feedback is welkom!

## 6. Privacybeleid online zetten (GitHub Pages)
1. GitHub → repository Spraakie → **Settings → Pages**.
2. Source: **Deploy from a branch** · Branch: **main** · map: **/docs** → Save.
3. Na een minuut staat het beleid op `https://iburgerogt013.github.io/Spraakie/privacy/`.

## 7. Licentievermeldingen
De app toont bij de modellen en op het tabblad Over de vermeldingen die de modellicenties vragen ("Built with
Llama", de Gemma-gebruiksvoorwaarden, pyannote en TitaNet). Lees de licenties zelf ook na; dit is geen juridisch advies.
