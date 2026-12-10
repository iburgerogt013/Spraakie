# Spraakie

Spraakie zet spraak om naar tekst en vat die tekst samen, **volledig lokaal op je telefoon of computer**.
Geen cloud, geen account, geen tracking: je stem en je tekst verlaten je apparaat nooit.

Beschikbaar voor **Android, Windows, macOS en Linux**, met één gedeelde codebasis: elke wijziging komt
op alle platforms terecht.

**Huidige versie: 2.0.0.** Downloads staan bij de [releases](https://github.com/iburgerogt013/Spraakie/releases).
Zie [CHANGELOG.md](CHANGELOG.md) voor wat er per versie veranderd is.

## Installeren

### Android
1. Download `Spraakie-2.0.0.apk` van de releasepagina op je Android-telefoon (Android 9 of nieuwer).
2. Open het bestand en sta installeren uit deze bron toe.
3. Open Spraakie, ga naar **Modellen** en download eenmalig een spraakmodel (en eventueel een taalmodel om samen te vatten).

Had je een testversie (0.1.0) geïnstalleerd? Die is met een andere sleutel ondertekend. Verwijder hem eerst;
let op: daarmee verdwijnen ook de notities en modellen van die versie.

### Windows, macOS en Linux
- **Windows 10/11** (x64 of ARM): via de Microsoft Store, of met het `.msi`-installatieprogramma. Dat is (nog)
  niet ondertekend, dus Windows SmartScreen vraagt om bevestiging ("Meer info → Toch uitvoeren").
- **macOS** (Apple-chip of Intel): `.dmg`. Niet ondertekend door Apple: open de app de eerste keer met
  rechtermuisklik → Open.
- **Linux** (x64): `.deb` (Debian, Ubuntu, Mint), `.rpm` (Fedora, openSUSE) of `.pkg.tar.zst` (Arch Linux,
  Manjaro, EndeavourOS: `sudo pacman -U Spraakie-<versie>-arch-x64.pkg.tar.zst`). Voor andere distributies is er
  een `.tar.gz` die je overal kunt uitpakken en starten met `Spraakie/bin/Spraakie`.

Op een HiDPI-scherm neemt Spraakie de schaal van het bureaublad over (KDE Plasma, GNOME, `GDK_SCALE`,
`QT_SCALE_FACTOR`, `Xft.dpi`). Te groot of te klein? Kies **Over → Weergavegrootte** of gebruik Ctrl + / Ctrl − /
Ctrl 0. De automatische schaal kun je ook zelf vastzetten, bijvoorbeeld `SPRAAKIE_SCALE=1.5 /opt/spraakie/bin/Spraakie`.

Werkgeheugen: 8 GB aanbevolen (4 GB is genoeg voor de kleine modellen). De app gebruikt alle
processortypes van oud (SSE4.2) tot nieuw (AVX-512) en kiest zelf de snelste route.

**GPU-versnelling** (Over → Instellingen → Versnelling met de GPU, standaard aan): transcriberen en
samenvatten gaan op de videokaart als die geschikt is: Vulkan op Windows en Linux (NVIDIA, AMD, Intel),
Metal op een Mac met Apple-chip, OpenCL op Snapdragon (Windows on ARM en Android). Zonder geschikte GPU,
of als het videogeheugen te klein is, gebruikt Spraakie gewoon de processor. Loopt Spraakie de eerste keer
vast op de GPU, dan staat de versnelling bij de volgende start vanzelf uit.

**Neural Engine** (Mac met Apple-chip): bij Modellen kun je per spraakmodel een Neural Engine-versie
downloaden (Core ML). Whisper gebruikt dan de NPU van je Mac voor het zwaarste deel van de spraakherkenning.
Aan- en uitzetten: Over → Instellingen → Versnelling met de Neural Engine.

**NPU voor samenvatten** (Over → Instellingen → Versnelling met de NPU, standaard aan): op Android-telefoons
met een Snapdragon 8 Gen 2 of nieuwer (Hexagon-NPU) en op Windows- en Linux-computers met een Intel Core
Ultra-processor (Intel AI Boost, via OpenVINO; het NPU-stuurprogramma van Intel moet geïnstalleerd zijn).
Op een Intel-NPU kan ook de spraakherkenning: download bij Modellen de NPU-versie van je spraakmodel
(de encoder van Whisper als ONNX-bestand, van Hugging Face onnx-community). Op een Intel-NPU duurt het laden
de eerste keer per model langer: OpenVINO bereidt het model dan voor en bewaart het resultaat. Lukt samenvatten op de NPU niet, dan neemt Spraakie automatisch de GPU of de processor.
Je notities staan in `%LOCALAPPDATA%\Spraakie` (Windows), `~/Library/Application Support/Spraakie` (macOS)
of `~/.local/share/spraakie` (Linux).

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

De versie geldt voor alle platforms en staat in `gradle.properties` (`spraakie.versionName` en
`spraakie.versionCode`). In de app zie je hem:

- als chip naast de titel bovenaan (bijvoorbeeld `v1.0.0`);
- onderaan het privacypaneel;
- op het tabblad **Over**, samen met de versies van whisper.cpp, llama.cpp en sherpa-onnx;
- op de desktop ook in de titelbalk.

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

### Desktop (Windows, macOS, Linux)

Benodigd: JDK 17+, CMake 3.22+, een C++-compiler (Visual Studio 2022+ op Windows, Xcode op macOS, gcc/clang
met Ninja op Linux) en `git`. Op Windows: `git config --global core.longpaths true`.

```bash
./gradlew :desktopApp:run
```

De eerste keer bouwt dit de C++-code voor je eigen computer (`:desktopApp:buildNative`). Installatieprogramma's
voor het eigen besturingssysteem maak je met:

```bash
./gradlew :desktopApp:packageDistributionForCurrentOS
```

Elk platform moet op dat platform zelf gebouwd worden. Dat doet de GitHub-workflow
[`desktop.yml`](.github/workflows/desktop.yml) voor Windows x64/ARM64, Linux x64 en macOS (Apple-chip en Intel),
inclusief een MSIX-pakket voor de Microsoft Store. Zie [`microsoft-store/`](microsoft-store/README.md).

**Release maken:** publiceer op GitHub een release met tag `v<versie>` (zelfde versie als in `gradle.properties`).
De workflow bouwt dan alle desktopversies en zet ze, met controlegetallen, vanzelf bij die release. Bij een
bestaande release kan het ook achteraf: **Actions → Desktop → Run workflow** met de tag. De Android-APK voeg je
zelf toe (die wordt ondertekend met je eigen sleutel, die niet op GitHub staat).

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
./gradlew :shared:desktopTest
./gradlew :app:testDebugUnitTest
./gradlew :desktopApp:jvmTest
```

- `:shared:desktopTest`: de gedeelde logica (tekstsplitsing, samenvatters, sprekers, prompts, resampler).
- `:app:testDebugUnitTest`: Android-schermen en -gedrag (Robolectric), met screenshots in `app/build/screenshots/`.
- `:desktopApp:jvmTest`: laadt de echte C++-bibliotheken op de desktop en test het inlezen van audio. Met
  `SPRAAKIE_TEST_MODELS_DIR` en `SPRAAKIE_TEST_AUDIO` draait ook de volledige keten (inlezen, transcriberen,
  sprekers, samenvatten) met echte modellen.

## Projectstructuur

```
shared/                      Gedeelde code voor alle platforms (Kotlin Multiplatform + Compose Multiplatform)
  src/jvmCommonMain/         Logica en alle schermen:
    engine/                  WhisperEngine, LlamaEngine, SpeakerDiarizer (JNI)
    model/                   Modelcatalogus en ModelManager (download, controle, import)
    speakers/                Woorden aan sprekers koppelen, sprekers tussen blokken koppelen, namen
    summary/                 Stijlen, prompts, opdelen van lange teksten, basissamenvatter
    data/                    Notities (JSON) en instellingen (DataStore)
    platform/                Platform-interface: wat elk besturingssysteem levert
    ui/                      Compose-schermen: opnemen, notitie, notities, modellen, over
  src/androidMain/           Android: microfoon, MediaCodec, bestandskiezer, delen
  src/desktopMain/           Desktop: Java Sound, audio-decoder, bestandsdialoog, klembord, e-mail
app/                         Android-app (dunne schil)
desktopApp/                  Desktop-app, installatiepakketten, MSIX voor de Microsoft Store
native/                      C++-brug naar whisper.cpp, llama.cpp (ggml) en sherpa-onnx; desktop ook audio-decoding
play-store/, microsoft-store/  Winkelteksten, afbeeldingen en stappenplannen
```

De native code draait op de CPU en, waar mogelijk, op de GPU. Er worden meerdere CPU-varianten van ggml
meegeleverd (Android: armv8.0 tot armv9.2; desktop: SSE4.2 tot AVX-512), en de app kiest bij het starten de
snelste die je apparaat ondersteunt. GPU-backends (losse bibliotheken, alleen geladen als ze werken):
Vulkan (Windows x64, Linux), Metal (macOS Apple-chip), OpenCL met Adreno-kernels (Windows ARM64, Android
arm64). NPU (`SPRAAKIE_NPU`, standaard aan): whisper.cpp's Core ML-encoder op macOS met Apple-chip (de encoders zelf
komen als losse download van Hugging Face, `ggml-<model>-encoder.mlmodelc.zip`); ggml-hexagon op Android arm64
(alleen met de Hexagon SDK: `-Pspraakie.hexagonSdk=<map>` of `HEXAGON_SDK_ROOT`); ggml-openvino op Windows x64
en Linux x64 voor samenvatten, plus whisper.cpp's OpenVINO-encoder voor spraakherkenning (in de losse
bibliotheek `spraakie-openvino`, die alleen geladen wordt als de NPU gebruikt wordt). Gradle haalt de
OpenVINO-runtime uit het `openvino`-pakket op PyPI, met vaste SHA-256, en levert alleen de kern, de C-API,
de NPU-plug-in, de ONNX-lezer en TBB mee. Test van de encoder zonder NPU: kopieer
`libopenvino_intel_cpu_plugin.so` naast de native bibliotheken en zet `SPRAAKIE_OPENVINO_ENCODER_DEVICE=CPU`. Bouwen zonder GPU-backends: `-Pspraakie.gpu=false`,
zonder OpenVINO: `-Pspraakie.npu=false` (desktop). Voor de Vulkan-backend is de
Vulkan SDK nodig (`glslc`, headers, SPIRV-Headers). Staat het project op Windows in een diepe map, zet
dan `SPRAAKIE_NATIVE_DIR` op een korte map (bijv. `C:\snb`): MSBuild kan geen paden langer dan 260 tekens maken.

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
