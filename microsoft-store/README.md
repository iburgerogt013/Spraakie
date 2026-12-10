# Spraakie in de Microsoft Store: stappenplan

De Windows-versie wordt op GitHub gebouwd (workflow **Desktop**). Die maakt per processortype een
MSIX-pakket voor de Store: `Spraakie-<versie>-x64.msix` en `Spraakie-<versie>-arm64.msix`.
Teksten en afbeeldingen voor de Store-pagina staan in deze map.

## 1. Ontwikkelaarsaccount
1. Ga naar <https://developer.microsoft.com/microsoft-store/register> en meld je aan als **particulier**
   (individual) met je Microsoft-account. Voor particulieren is aanmelden gratis; zie je toch een
   bedrag, kijk dan of je via de nieuwe aanmeldroute op die pagina bent binnengekomen.
2. Je komt in **Partner Center** (<https://partner.microsoft.com/dashboard>).

## 2. Naam reserveren en identiteit overnemen
1. **Apps en games → Nieuw product → MSIX- of PWA-app**, naam: `Spraakie` (lukt dat niet, dan bijvoorbeeld
   `Spraakie – spraak naar tekst`).
2. Open **Productbeheer → Productidentiteit**. Daar staan drie waarden:
   - `Package/Identity/Name` (bijv. `12345Igor.Spraakie`)
   - `Package/Identity/Publisher` (bijv. `CN=ABCD1234-…`)
   - `Package/Properties/PublisherDisplayName`
3. Zet ze in GitHub als **repository-variabelen**: Settings → Secrets and variables → Actions → tab
   *Variables* → *New repository variable*:
   - `MSIX_IDENTITY_NAME`
   - `MSIX_PUBLISHER`
   - `MSIX_PUBLISHER_DISPLAY_NAME`

   Het zijn geen geheimen; ze komen in het pakket te staan.

## 3. Pakketten bouwen
Elke keer dat je op GitHub een release publiceert, bouwt de workflow **Desktop** alles en zet de bestanden
vanzelf bij die release. Voor de Store heb je nodig:
- `Spraakie-<versie>-windows-x64.msix`
- `Spraakie-<versie>-windows-arm64.msix`

Zijn de identiteitswaarden (stap 2) pas later ingesteld, start de workflow dan opnieuw: **Actions → Desktop →
Run workflow**, vul bij *tag* de release in (bijv. `v2.0.0`). De bestanden bij de release worden dan vervangen.

Het pakket hoef je niet zelf te ondertekenen: dat doet de Store.

## 4. Inzending maken (Partner Center → Spraakie → Inzending starten)

**Prijzen en beschikbaarheid:** gratis; markten naar keuze (bijvoorbeeld alle markten).

**Eigenschappen:**
- Categorie: *Productiviteit*.
- Privacybeleid: `https://iburgerogt013.github.io/Spraakie/privacy/`
- Website: `https://iburgerogt013.github.io/Spraakie/`
- Contact/ondersteuning: `Igor.burger@gmail.com`
- Systeemvereisten: minimaal 8 GB werkgeheugen aanbevolen; microfoon voor opnemen.

**Leeftijdsclassificatie (IARC-vragenlijst):** zelfde antwoorden als voor Google Play: geen geweld, seks,
grof taalgebruik, gokken, aankopen of uitwisseling tussen gebruikers; de app maakt AI-samenvattingen van
tekst van de gebruiker zelf, die in de app gemeld kunnen worden.

**Pakketten:** upload beide `.msix`-bestanden (x64 en arm64). Bij het uploaden vraagt Partner Center om
uitleg bij de beperkte functie `runFullTrust`. Gebruik deze tekst:

> Spraakie is a desktop app (Compose for Desktop on the Java runtime) packaged with MSIX. It needs
> runFullTrust to run its own native libraries (whisper.cpp, llama.cpp, ONNX Runtime) for on-device
> speech recognition and summarisation. All processing happens locally; the app only uses the internet
> to download models the user chooses.

**Store-vermeldingen (Nederlands, en eventueel Engels):**
- Beschrijving: `store-description-nl.txt` / `store-description-en.txt`
- Korte beschrijving: `store-short-nl.txt` / `store-short-en.txt`
- Schermafbeeldingen: `graphics/desktop-*.png` (1920×1080)
- Logo's: `graphics/store-logo-300.png` (1:1) en `graphics/poster-720x1080.png` (2:3)
- Wat is er nieuw: de bovenste versie uit `CHANGELOG.md`.

**Opmerkingen voor certificering** (optioneel, helpt de beoordelaar):
> To try it: open the "Modellen" tab and download "Whisper Tiny" (32 MB). Then click the microphone on
> "Opnemen", speak, and click stop. Optional: download "Gemma 3 1B" to summarise.

Dien in. Certificering duurt meestal een paar werkdagen.

## 5. Updates
Verhoog `spraakie.versionName` en `spraakie.versionCode` in `gradle.properties` (de Store eist een
hogere versie), voer de workflow opnieuw uit en maak in Partner Center een nieuwe inzending met de nieuwe
MSIX-bestanden.

## Buiten de Store
De workflow maakt ook gewone installatieprogramma's (`.msi` en `.exe`). Die zijn niet ondertekend: Windows
SmartScreen waarschuwt dan bij het installeren ("Meer info → Toch uitvoeren"). Ondertekenen kan met een
eigen code-signing-certificaat; via de Store is dat niet nodig.
