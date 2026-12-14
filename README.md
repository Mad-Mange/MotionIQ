# MotionIQ · Android

Tänd lampan med mobilen i handen, utan att leta efter en knapp. Skaka två gånger för att tända och två gånger till för att släcka. Allt stannar i telefonen: ingen inloggning, reklam, nätverkstrafik eller mikrofon.

Version 0.1.0 är provad i emulator, **inte på fysisk telefon**. Se [HANDOVER.md](HANDOVER.md) för testresultat och vad som återstår.

## Installera

Kräver Android 8.0 (API 26) eller senare.

1. Slå på USB-felsökning i telefonens utvecklaralternativ och anslut den.
2. Bygg och installera från projektroten i PowerShell:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\jdk-21.0.12.1+1"   # eller en annan JDK 21
.\gradlew.bat :app:assembleDebug
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

I Android Studio räcker det att öppna mappen och trycka Run. SDK-sökvägen ligger i `local.properties` (`sdk.dir=...`), som inte ska checkas in.

## Använda

| Vill du | Gör så här |
|---|---|
| Tända eller släcka | Tryck på den runda knappen. Kameratillstånd efterfrågas första gången ficklampan tänds |
| Tända med skakning | Slå på **Skakstyrning** på Hem. Gäller medan appen är öppen |
| Släcka snabbt | Skaka två gånger eller lägg telefonen stilla med skärmen nedåt i en knapp sekund |
| Ändra tiden | 15 s, 30 s, 1 min eller **Egen tid**, 5 s till 60 min. **+15 s** förlänger |
| Få mer tid automatiskt | **Inställningar → Smart Timeout**. Vinkla telefonen under de sista 5 sekunderna. Högst tre gånger starttiden |
| Använda med släckt skärm | **Inställningar → Fungera med släckt skärm**. Visar en notis med **Släck** och **Stoppa övervakning** |
| Få ett mjukt skärmljus | Välj **Stearinljus**. Använder skärmen, inte blixten, och behöver inget tillstånd |
| Lära appen din skakning | **Träna**: fem skakningar, fem vardagsrörelser och ett kort prov |

Fickskyddet stoppar bara tändning, aldrig släckning. Bakgrundsläget startar aldrig av sig självt efter en omstart av telefonen. Öppna appen en gång.

## Utveckla

| Plats | Innehåll |
|---|---|
| `core/` | Ren Kotlin: gester, ljusets tillståndsmaskin, timer, statistik, kalibrering. Ingen Android-kod |
| `app/` | Compose-gränssnitt, blixt, sensorer, förgrundstjänst, DataStore och Room |
| `docs/` | Specifikation och testprotokoll |
| `docs/ursprung/` | Den ursprungliga startkoden och smoke-testerna, oförändrade |

```powershell
.\gradlew.bat :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
.\gradlew.bat :app:connectedDebugAndroidTest   # kräver telefon eller emulator
```

Låsta versioner, alla i `gradle/libs.versions.toml` utom Gradle som ligger i wrappern:

| Del | Version |
|---|---|
| Gradle / Android Gradle Plugin | 9.8.2 / 9.4.1 |
| Kotlin / KSP | 2.4.21 / 2.3.15 |
| Compose BOM | 2026.09.00 |
| Room / DataStore | 2.8.5 / 1.3.0 |
| compileSdk, targetSdk / minSdk | 37 / 26 |
