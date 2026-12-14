# Överlämning · MotionIQ 0.1.0

2026-12-14. Alla steg i AGENTS.md är genomförda. Appen är **inte provad på fysisk telefon**, så gesternas träffsäkerhet, batteriförbrukning och funktion med låst skärm är obevisade.

## Leverans

| | |
|---|---|
| Debug-APK | `app\build\outputs\apk\debug\app-debug.apk` (13,3 MB) |
| SHA-256 | `f31bf421819713f89cdebe793c8821b6170bc0dc52610ddf91488f5a6651b855` |
| Release | `app\build\outputs\apk\release\app-release-unsigned.apk` (1,7 MB), osignerad |

APK-filerna ligger inte i Git. Bygg dem enligt README. Ett eget bygge får en annan kontrollsumma, eftersom debugnyckeln skiljer sig mellan datorer.

## Testutfall

| Kommando | Utfall |
|---|---|
| `gradlew.bat clean :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | Godkänt |
| – `:core:test` | 99 tester, 0 fel |
| – `:app:testDebugUnitTest` | 15 tester, 0 fel |
| – `:app:lintDebug` | 0 anmärkningar |
| `gradlew.bat :app:connectedDebugAndroidTest` | 9 tester, 0 fel, 0 överhoppade. Emulator, Android 16 (API 36) |
| `gradlew.bat :app:assembleRelease` | Godkänt. Röktestad i emulator med debugnyckel: skaka, släck, statistik |

- **Mutationsprov:** elva avsiktliga fel lades in i `core`. Nio fångades direkt. De två andra ledde till `LightMachineTest` och fångas nu.
- **Borttaget test:** ett instrumenterat test som kontrollerade att övervakningen är av från början är borttaget (10 → 9). Samma sak täcks av `skakstyrning ar av fran borjan och sensorerna ligger nere` i `core`, och uppmättes i emulatorn: 0 sensoranslutningar av, 2 på.

## Testprotokoll (docs/ACCEPTANCE.md)

Emulator: AVD `hb_test`, Android 16, app 0.1.0, **ingen väckande accelerometer**, simulerade sensorvärden. Tider är lästa ur kameratjänstens logg, inte med extern klocka.

| ID | JUnit/Robolectric | Emulator | Telefon |
|---|---|---|---|
| 01 Toppavstånd | Godkänd | – | Ej körd |
| 02 Fickskydd | Godkänd | Godkänd | **Ej körd, krävs** |
| 03 Skärm nedåt | Godkänd | Godkänd | **Ej körd, krävs** |
| 04 Egen tid | Godkänd | Godkänd | Ej körd |
| 05 Smart Timeout | Godkänd, hela 30 s-serien | Godkänd, 15 s med tak 45 s: uppmätt 45 s | Ej körd |
| 06 Gammal timer, rotation | Godkänd | Godkänd | Ej körd |
| 07 Nekad kamera, stearinljus | Godkänd | Godkänd | **Ej körd, krävs** |
| 08 Kamerakonflikt | Godkänd | Delvis: kameraappen godkänd, systempanelen ej körd | **Ej körd, krävs** |
| 09 Statistik över midnatt | Godkänd | – | Ej körd |
| 10 Kalibrering | Godkänd | Godkänd | Ej körd |
| 11 Stopp och processdöd | Godkänd | Godkänd | **Ej körd, krävs** |
| 12 Låst 15 min, 30 s timeout | – | Ej körd. Delprov: 15 s i tvingad doze uppmätt 15 s, 30 s med släckt skärm uppmätt 30 s | **Ej körd, krävs** |
| 13 Batterisparläge, omstart | Ingen autostart i manifestet | Delvis: batterisparläge, utan väckande sensor och processdöd godkända. Omstart av enheten ej körd | **Ej körd, krävs** |
| 14 Ficka 30 min, 30 gester | – | Ej körd | **Ej körd, krävs** |
| 15 Batteri över två nätter | – | Ej körd | **Ej körd, krävs** |
| 16 Reservlägen och tillgänglighet | Godkänd: saknad blixt och sensorer | Delvis: nekad notis och 200 % text godkända. TalkBack ej körd | Ej körd |

## Nästa test på telefon

Anteckna modell, Android-version och vad **Inställningar → Telefonens delar** visar.

1. **Grunden, 5 min.** Installera. Tänd och släck med knapp, skakning och skärmen nedåt. Prova i mörkt rum utan att täcka sensorn.
2. **Kamerakonflikt, 2 min.** Tänd, öppna kameraappen. Tänd igen och släck via systempanelen. Appen ska visa rätt läge båda gångerna.
3. **Låst skärm, 20 min (12, 13).** Slå på bakgrundsläget, lås i 15 min, skaka och ta tid på 30 s. Upprepa i batterisparläge och efter omstart av telefonen.
4. **Fickan, 30 min (14).** Mål: 0 oavsiktliga tändningar och minst 27 av 30 avsiktliga. Ändra känsligheten om det inte nås.
5. **Batteri, två nätter (15).** Samma inställningar, övervakning av respektive på.
6. **TalkBack (16).** Kontrollera att Släck går att nå i båda ljuslägena och i notisen.

## Kända begränsningar

- **Tröskelvärdena är oprövade.** Alla gester hittills är konstgjorda och nästan identiska. Att profilen klarade provet i emulatorn säger inget om riktiga skakningar.
- **Bara Android 16 är körd.** Appen tillåter Android 8 till 15 och siktar på API 37, men ingen av dem är testad.
- **Utan väckande rörelsesensor kan skakning med släckt skärm utebli.** Appen visar en varning om det.
- **Närhetssensorn är på så länge övervakningen är på.** Vissa telefoner har en virtuell närhetssensor som kanske bara fungerar i samtal. Då blockeras tändning med skakning, medan knappen fungerar.
- **Tillverkares batterihantering kan stoppa bakgrundstjänsten.** Den startar inte om sig själv. Öppna appen igen.
- **Kalibrera om** i dialogen om ändrad känslighet öppnar sidan Träna. Inspelningen startas med ett tryck till där.
- **Batteriskillnad visas inte i statistiken.** Den går inte att mäta meningsfullt för korta ljuspass.

## Beslut att känna till

- Skakning rör aldrig en lampa som tänts av en annan app. Knappen och notisen kan släcka den.
- Vibration är av från början.
- `setTorchMode` fungerade utan kameratillstånd i emulatorn. Appen begär det ändå, eftersom specifikationen säger det och förgrundstjänsten av typen `camera` kräver det.
- Google Play kräver en motivering för den tjänsttypen, och releasebygget behöver en egen signeringsnyckel. Inget av det är gjort.

## Ändrade filer

- **Flyttade:** `starter/MotionCore.kt` och `tests/Smoke.kt` ligger oförändrade i `docs/ursprung/` med ändelsen `.txt`. START_HERE.txt nämner fortfarande de gamla platserna.
- **Omskriven:** `README.md`.
- **Oförändrade:** `AGENTS.md`, `START_HERE.txt`, `docs/*.md`.
- **Nya:** `core/`, `app/`, `gradle/`, Gradle-filerna i roten, `gradlew`, `gradlew.bat`, `.gitignore`, `.gitattributes`, `local.properties` (ignoreras av Git), `HANDOVER.md`.
