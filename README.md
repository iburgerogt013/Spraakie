# Spraakie

Een Android-app die spraak omzet naar tekst en die tekst samenvat, **volledig lokaal op je telefoon**.
Geen cloud, geen account, geen tracking: je stem en je tekst verlaten je toestel nooit.

**Huidige versie: 1.1.1.** Download de APK bij de [releases](https://github.com/iburgerogt013/Spraakie/releases).
Zie [CHANGELOG.md](CHANGELOG.md) voor wat er per versie veranderd is.

## Installeren

1. Download `Spraakie-1.1.1.apk` van de releasepagina op je Android-telefoon (Android 9 of nieuwer).
2. Open het bestand en sta installeren uit deze bron toe.
3. Open Spraakie, ga naar **Modellen** en download eenmalig een spraakmodel (en eventueel een taalmodel om samen te vatten).

Had je een testversie (0.1.0) geïnstalleerd? Die is met een andere sleutel ondertekend. Verwijder hem eerst;
let op: daarmee verdwijnen ook de notities en modellen van die versie.

## Wat kan het?

- **Opnemen en transcriberen** met [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (OpenAI Whisper), met live voortgang en tussentekst.
- **Audiobestanden transcriberen**, bijvoorbeeld spraakmemo's (m4a, mp3, ogg, wav, …).
- **Samenvatten met een lokaal taalmodel** via [llama.cpp](https://github.com/ggml-org/llama.cpp), in zeven stijlen:
  - Kort: de kern in 2–3 zinnen
  - Kernpunten: de belangrijkste punten als lijst
  - Actiepunten: taken, afspraken en deadlines als checklist
  - Notulen: onderwerpen, besluiten en acties
  - Eenvoudige taal: uitgelegd op B1-niveau
  - Uitgebreid: per onderwerp, met details
  - Eigen opdracht: je schrijft zelf wat er moet gebeuren
- **Sprekers herkennen** (optioneel): de tekst wordt verdeeld in beurten met Spreker 1, Spreker 2, …
  Tik op een spreker om er een naam van te maken; die naam komt ook in de samenvattingen. Werkt in elke taal,
  via [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) met pyannote-segmentatie en NeMo TitaNet Small.
- **Basismethode zonder AI-model**: kiest direct de belangrijkste zinnen (voor Kort, Kernpunten, Actiepunten en Notulen).
- Lange opnames worden automatisch in delen samengevat en daarna samengevoegd.
- Notities met zoeken, bewerken, kopiëren en delen.
- AI-samenvattingen melden bij de ontwikkelaar (ongepast of onjuist), vanuit de app.

## Duidelijk lokaal

- Elk scherm toont rechtsboven een groen **"100% lokaal"**-label. Tik erop voor uitleg: welke modellen er
  draaien, en een live netwerkstatus ("Netwerk: offline" of "verbonden, niet gebruikt").
- Het opnamescherm toont steeds **"Verwerking op dit toestel"**, met het model, de taal en het aantal rekenkernen.
- Tijdens het samenvatten staat er "Wordt lokaal gegenereerd…" en daarna de snelheid in tokens per seconde.
- Internet wordt alleen gebruikt als je zelf op **Downloaden** tikt bij een model. Downloads worden
  gecontroleerd met SHA-256 en kunnen na een onderbreking verder gaan.
- Android-back-ups en apparaatoverdracht staan uit (`allowBackup=false`, `data_extraction_rules.xml`),
  dus ook notities gaan niet naar Google Drive.

## Versie

De versie staat in `app/build.gradle.kts` (`versionName` en `versionCode`). In de app zie je hem:

- als chip naast de titel bovenaan (bijvoorbeeld `v1.0.0`);
- onderaan het privacypaneel;
- op het tabblad **Over**, samen met de versies van whisper.cpp en llama.cpp.

## Modellen

Modellen worden eenmalig binnen de app gedownload van Hugging Face. Je kunt ook zelf een model importeren:
een `.bin` voor Whisper of een `.gguf` voor llama.cpp.

| Soort | Model | Grootte | Opmerking |
| --- | --- | --- | --- |
| Spraak | Whisper Tiny (q5_1) | 32 MB | razendsnel |
| Spraak | Whisper Base (q5_1) | 60 MB | snel |
| Spraak | **Whisper Small (q5_1)** | 190 MB | aanbevolen voor Nederlands |
| Spraak | Whisper Large v3 Turbo (q5_0) | 574 MB | beste kwaliteit |
| Samenvatten | **Gemma 3 1B (Q4_K_M)** | 806 MB | aanbevolen |
| Samenvatten | Qwen 3.5 2B (Q4_K_M) | 1,3 GB | volgt instructies goed |
| Samenvatten | Llama 3.2 3B (Q4_K_M) | 2,0 GB | 4 GB+ werkgeheugen |
| Samenvatten | Gemma 3 4B (Q4_K_M) | 2,5 GB | beste kwaliteit, 6 GB+ |
| Sprekers | pyannote segmentation 3.0 (int8) + NeMo TitaNet Small | 42 MB | optioneel, voor gesprekken |

Kleine taalmodellen kunnen fouten maken. De app laat dat ook zien.

## Bouwen

Benodigd:

- Android Studio (recente versie) of de Android SDK command-line tools
- JDK 17 of nieuwer
- Android SDK Platform 37.1, NDK `30.0.16248370` en CMake `3.31.6` (Android Studio installeert ze automatisch)
- `git` op je PATH: CMake haalt bij de eerste build llama.cpp (`v1.1.1`) en whisper.cpp (`v1.9.6`) op

```bash
./gradlew assembleDebug
```

De eerste build compileert de native AI-code en duurt daardoor 10–20 minuten. Wil je het sneller,
bouw dan alleen voor telefoons (arm64):

```bash
./gradlew assembleDebug -Pspraakie.abis=arm64-v8a
```

De APK komt in `app/build/outputs/apk/`. Standaard wordt gebouwd voor `arm64-v8a` (telefoons) en `x86_64` (emulator).

### Release bouwen en ondertekenen

Een release wordt ondertekend met de releasesleutel. Die staat **nooit** in de repository; geef de gegevens mee
via `~/.gradle/gradle.properties` of omgevingsvariabelen:

```properties
spraakie.storeFile=/pad/naar/spraakie-release.jks
spraakie.storePassword=...
spraakie.keyAlias=spraakie
spraakie.keyPassword=...
```

(Of als omgevingsvariabelen: `SPRAAKIE_STOREFILE`, `SPRAAKIE_STOREPASSWORD`, `SPRAAKIE_KEYALIAS`, `SPRAAKIE_KEYPASSWORD`.)

```bash
./gradlew assembleRelease bundleRelease
```

Dit levert de APK (`app/build/outputs/apk/release/`) en de bundel voor Google Play (`app/build/outputs/bundle/release/`).
Zonder releasesleutel wordt de release-build met de debug-sleutel ondertekend, zodat je hem toch kunt testen.

Bij een nieuwe versie: verhoog `versionCode` en `versionName` in `app/build.gradle.kts` en vul `CHANGELOG.md` aan.

## Google Play

Alles voor de Play Store staat in [`play-store/`](play-store/README.md): een stappenplan met de antwoorden voor de
Play Console, winkelteksten (Nederlands en Engels) en afbeeldingen. Het privacybeleid staat in `docs/` en wordt via
GitHub Pages gepubliceerd. Vul het contactadres overal in met:

```bash
./tools/set-contact-email.sh jouwadres@gmail.com
```

## Testen

```bash
./gradlew testDebugUnitTest -Pspraakie.abis=arm64-v8a
```

Dit draait de unit tests (tekstsplitsing, basissamenvatter, Markdown, resampler, catalogus) en maakt
screenshots van de schermen in `app/build/screenshots/` (Robolectric, met voorbeelddata).

## Projectstructuur

```
app/src/main/cpp/            JNI-brug naar whisper.cpp en llama.cpp (gedeelde ggml-runtime)
                             en naar sherpa-onnx voor sprekerherkenning (libspraakie-diarize)
app/src/main/java/nl/spraakie/
  engine/                    WhisperEngine, LlamaEngine, native laden
  audio/                     AudioRecorder (16 kHz PCM) en AudioDecoder (bestanden → PCM)
  model/                     Modelcatalogus en ModelManager (download, controle, import)
  speakers/                  Woorden aan sprekers koppelen, sprekers tussen blokken koppelen, namen
  summary/                   Stijlen, prompts, opdelen van lange teksten, basissamenvatter
  data/                      Notities (JSON in app-opslag) en instellingen (DataStore)
  ui/                        Compose-schermen: opnemen, notitie, notities, modellen, over
```

De native code draait op de CPU. Er worden meerdere CPU-varianten van ggml meegeleverd (armv8.0 tot armv9.2),
en de app kiest bij het starten de snelste die je telefoon ondersteunt.

## Bekende beperkingen

- Opnemen werkt zolang de app open is (het scherm blijft aan). Opnemen op de achtergrond komt later.
- Downloads lopen binnen de app. Wordt de app afgesloten, dan gaat de download de volgende keer verder.
- De interface is in het Nederlands.
- Sprekerherkenning is niet perfect. Heel korte beurten ("ja", "akkoord"), door elkaar praten en stemmen die erg
  op elkaar lijken gaan soms mis. Kies het aantal sprekers als je dat weet; dat helpt. Op testgesprekken was
  85–90% van de tekst aan de juiste spreker gekoppeld.
- Sprekerherkenning kost extra tijd na het omzetten naar tekst (op een computer ongeveer 5 seconden per minuut
  audio; op een telefoon langer) en werkt alleen voor nieuwe opnames, omdat de audio daarna wordt weggegooid.

## Licenties

Spraakie gebruikt whisper.cpp en llama.cpp (MIT), en sherpa-onnx (Apache 2.0) met ONNX Runtime (MIT) voor
sprekerherkenning; de header `app/src/main/cpp/third_party/sherpa-onnx/c-api.h` staat er met de bijbehorende
licentie. De sherpa-onnx-bibliotheken voor Android worden bij het bouwen gedownload (vaste versie, SHA-256-controle).

De modellen hebben hun eigen licenties. Die staan in de app bij elk model: Whisper heeft MIT, Qwen Apache 2.0,
Gemma de Gemma-gebruiksvoorwaarden, Llama de Llama 3.2 Community License, pyannote segmentation 3.0 MIT en
NVIDIA NeMo TitaNet Small CC BY 4.0.
