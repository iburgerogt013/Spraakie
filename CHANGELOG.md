# Wijzigingen

## 2.3.0 – december 2026

### Nieuw: de NPU voor samenvatten (Snapdragon, Intel) en transcriberen (Intel)
- **Android-telefoons met Snapdragon 8 Gen 2 of nieuwer**: samenvatten kan nu op de Hexagon-NPU.
- **Windows- en Linux-computers met Intel Core Ultra**: samenvatten én transcriberen kunnen nu op de NPU
  (Intel AI Boost), via OpenVINO. Het NPU-stuurprogramma van Intel moet geïnstalleerd zijn.
  - Samenvatten gebruikt de NPU vanzelf.
  - Voor transcriberen download je bij **Modellen** de NPU-versie van je spraakmodel (van 17 MB voor Tiny
    tot 1,3 GB voor Large v3 Turbo). Het zwaarste deel van de spraakherkenning gaat dan naar de NPU.
  - De eerste keer per model duurt het laden langer; daarna gaat het sneller, omdat het voorbereide model
    bewaard blijft.
- Staat standaard aan: **Over → Instellingen → Versnelling met de NPU**. Bij **Over → Techniek** zie je welke
  NPU Spraakie gebruikt.
- Lukt een samenvatting niet op de NPU (bijvoorbeeld bij Qwen 3.5, dat de NPU-driver niet aankan), dan maakt
  Spraakie hem meteen op de GPU of de processor. Kan de NPU een spraakmodel niet draaien, dan merkt Spraakie
  dat al bij het laden en transcribeert zonder NPU. Loopt Spraakie vast tijdens het gebruik van de NPU, dan gaat
  die bij de volgende start vanzelf uit. Ook op de NPU gaat er niets naar internet.

### Verbeterd
- **Transcriberen op de GPU van Snapdragon-telefoons en -laptops (Adreno)** crashte bij het laden van het
  spraakmodel. Opgelost.
- De beveiliging tegen vastlopen onthoudt nu per model of de GPU of NPU werkt, en houdt op Android geen rekening
  meer met een app die je zelf hebt weggeveegd of die Android heeft afgesloten.
- **Crashrapport**: stopte Spraakie onverwacht, dan staat er bij **Over** een rapport dat je kunt delen met de
  ontwikkelaar. Ook nieuw: **Over → Techniek → Logboek delen**, voor problemen zonder crash. In beide staat niets
  van je opnames, teksten of notities.
- Start de NPU niet, dan zegt Spraakie nu waarom, in plaats van dat er geen geschikte NPU is.

## 2.2.0 – 10 december 2026

### Nieuw: de Neural Engine op een Mac met Apple-chip
- Spraakherkenning kan nu de Neural Engine (de NPU van je Mac) gebruiken. Download daarvoor bij
  **Modellen** de Neural Engine-versie van je spraakmodel (van 15 MB voor Tiny tot 1,2 GB voor Large v3 Turbo).
- Staat standaard aan zodra die versie er is: **Over → Instellingen → Versnelling met de Neural Engine**.
  De eerste keer bereidt macOS het model voor; dat kan een paar minuten duren.
- Net als bij de GPU: loopt Spraakie vast tijdens het gebruik van de Neural Engine, dan gaat die bij de
  volgende start vanzelf uit. Ook op de Neural Engine gaat er niets naar internet.
- Bij **Over → Techniek** zie je nu ook of je apparaat een NPU kan gebruiken.

## 2.1.0 – 10 december 2026

### Nieuw: versnelling met de GPU
- Transcriberen en samenvatten kunnen nu op de videokaart (GPU), op alle platforms:
  - **Windows en Linux**: via Vulkan, voor NVIDIA-, AMD- en Intel-videokaarten.
  - **Mac met Apple-chip**: via Metal.
  - **Snapdragon** (Windows-laptops met Snapdragon X en Android-telefoons): via OpenCL op de Adreno-GPU.
- Staat standaard aan: **Over → Instellingen → Versnelling met de GPU**. Daar zie je ook welke GPU Spraakie
  gebruikt. Zonder geschikte GPU, of met te weinig videogeheugen, gebruikt Spraakie de processor.
- Veiligheid voorop: loopt Spraakie de eerste keer vast tijdens het gebruik van de GPU (bijvoorbeeld door een
  oude driver), dan staat de versnelling bij de volgende start vanzelf uit.
- Alles blijft lokaal: ook op de GPU gaat er niets naar internet.

## 2.0.2 – 10 december 2026

### Linux
- Nieuw: een pakket voor **Arch Linux** (ook Manjaro en EndeavourOS), te installeren met `pacman -U`, plus een
  PKGBUILD. Daarnaast een losse `.tar.gz` voor elke andere distributie.
- Na het bijwerken met het RPM-pakket (Fedora, openSUSE) verdween Spraakie uit het menu, zodat je eerst
  moest de-installeren. Dat is opgelost: de menu-ingang blijft voortaan staan, ook bij de update vanaf 2.0.0
  of 2.0.1.

### Voor Android, Windows en macOS
- Geen veranderingen.

## 2.0.1 – 10 december 2026

### Computer
- Scherpe en goed leesbare weergave op HiDPI-schermen onder Linux: Spraakie neemt de schaal van KDE Plasma,
  GNOME en andere bureaubladen over (eerder was alles te klein). Het venster opent ook groter.
- Nieuw: **Weergavegrootte** onder Over → Instellingen (75%–250%), en sneltoetsen Ctrl + / Ctrl − / Ctrl 0
  (Cmd op de Mac). Handig als je alles net wat groter of kleiner wilt.

### Voor Android
- Geen veranderingen.

## 2.0.0 – 10 december 2026

### Nieuw: Spraakie voor Windows, macOS en Linux
- Dezelfde app op de computer: opnemen, audiobestanden omzetten, sprekers herkennen en samenvatten, volledig
  lokaal. Alle schermen en functies zijn gedeeld met de Android-app; nieuwe functies komen voortaan op alle
  platforms tegelijk.
- Windows 10/11 (x64 en ARM), macOS (Apple-chip met Metal-versnelling, en Intel) en Linux (x64).
- Audiobestanden: WAV, MP3, FLAC en OGG overal; M4A/AAC via Windows en macOS zelf (op Linux met ffmpeg).
- Brede vensters krijgen een zijbalk met tabbladen en een prettige leesbreedte (ook op Android-tablets).
- Teksten passen zich aan: "je computer" en "klik" op de desktop, "je toestel" en "tik" op Android.

### Voor Android
- Geen zichtbare veranderingen; de app is intern omgebouwd naar de gedeelde code. Je notities en instellingen
  blijven gewoon bewaard.

## 1.1.1 – 10 december 2026

Voorbereiding op Google Play.

### Nieuw
- **AI-tekst melden.** Klopt een samenvatting niet of is hij ongepast? Kies in het menu van de samenvatting
  "Melden". Je kiest een reden en eventueel een toelichting; de melding wordt een e-mail aan de ontwikkelaar
  die je eerst zelf ziet. De opname en transcriptie worden nooit meegestuurd. Gemelde samenvattingen krijgen
  het label "gemeld".
- **Licenties en vermeldingen** op het tabblad Over en bij de modellen (zoals "Built with Llama" en de
  Gemma-gebruiksvoorwaarden).
- **Contact en privacy** op het tabblad Over, met een link naar het privacybeleid.

## 1.1.0 – 9 december 2026

### Nieuw
- **Sprekers herkennen.** Zet bij Opnemen "Sprekers herkennen" aan en de transcriptie wordt verdeeld in beurten:
  Spreker 1, Spreker 2, enzovoort, elk met een eigen kleur. Werkt in elke taal en volledig op je telefoon.
- Kies het aantal sprekers (2 tot 6) als je dat weet, of laat Spraakie het zelf bepalen.
- Tik op een spreker om een naam te geven, bijvoorbeeld "Sanne". De naam wordt aangepast in de tekst en in de
  samenvattingen van die notitie.
- AI-samenvattingen gebruiken de sprekernamen, zodat bijvoorbeeld bij Actiepunten staat wie wat gaat doen.
- Nieuw, optioneel model op het tabblad Modellen: "Sprekerherkenning" (42 MB).

### Goed om te weten
- Lange opnames worden in blokken van 10 minuten verwerkt, zodat het geheugengebruik beperkt blijft.
- De APK wordt groter door de rekenbibliotheek voor sprekerherkenning (ONNX Runtime): 42 MB in plaats van 20 MB.
  Via de Play Store krijgt een telefoon alleen het eigen deel, ongeveer 10 MB extra.
- Sprekerherkenning werkt alleen voor nieuwe opnames en is niet perfect bij heel korte beurten of door elkaar praten.

## 1.0.1 – 8 december 2026

### Opgelost
- Na het eerste gebruik (via **Model kiezen** naar Modellen) bleef het tabblad **Opnemen** hangen op Modellen,
  waardoor je pas na het herstarten van de app kon opnemen. Opnemen werkt nu meteen na het downloaden van een model.

## 1.0.0 – 8 december 2026

Eerste officiële release.

### Functies
- Spraak naar tekst op je telefoon met Whisper (Tiny, Base, Small en Large v3 Turbo), live opnemen of een audiobestand importeren.
- Samenvatten op je telefoon in zeven stijlen: Kort, Kernpunten, Actiepunten, Notulen, Eenvoudige taal, Uitgebreid en Eigen opdracht.
- Kies tussen een AI-model (Gemma 3 1B/4B, Qwen3.5 2B, Llama 3.2 3B) of de snelle basismethode zonder model.
- Notities bewaren, doorzoeken, hernoemen, kopiëren en delen.
- Modellen eenmalig downloaden met SHA-256-controle en hervatten na onderbreking; daarna volledig offline.
- Altijd zichtbaar dat alles lokaal draait ("100% lokaal" met live netwerkstatus) en welke versie je gebruikt.
- Licht en donker thema.

### Verbeterd sinds de testversie 0.1.0
- De bovenbalk valt niet meer onder de statusbalk van de telefoon.
- De gekozen samenvattingsstijl is duidelijker te zien.
- Lange titels worden netjes afgekort; het notitiescherm heeft een rustigere bovenbalk.
- Als de vrije opslag niet uit te lezen is, toont de app geen "0 B" meer en blokkeert hij het downloaden niet.

### Let op
- Vanaf 1.0.0 is de app ondertekend met een vaste releasesleutel. Een testversie 0.1.0 moet je eerst verwijderen
  (dat wist ook de notities en modellen van die versie).
