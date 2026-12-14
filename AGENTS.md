# MotionIQ – implementeringsuppdrag

Målet är att kunna tända lampan med mobilen i handen utan att leta efter en knapp. Prioritera att den alltid går att släcka, att oavsiktliga tändningar är sällsynta och att viloströmmen är låg.

## Genomför i följande ordning

1. Kontrollera JDK, SDK, adb och befintliga filer. Skapa ett Android Studio-projekt i roten med Kotlin, Compose Material 3, Gradle Kotlin DSL och wrapper. Välj kompatibla stabila versioner, lås dem och dokumentera dem. Föreslaget minSdk 26, aktuell stabil target och compile SDK, applicationId se.motioniq. Använd svenska strängresurser. Ingen inloggning, reklam, molntrafik eller mikrofon.
2. Skapa en ren Kotlin-modul :core och Android-modulen :app. Flytta startkoden till core och portera smoke-testerna till namngivna JUnit-tester. Undvik dubbla implementationer. Injicera klocka, sensorflöde, ljusstyrning och lagring så att tester fungerar utan hårdvara. Använd StateFlow och ViewModel.
3. Bygg först manuell lampa, synkroniserad hårdvarustatus, timer och startsida. Koppla sedan skakning, fickskydd, Flip to Off och Smart Timeout. Testa förgrund före låst skärm. Håll bakgrundsläget separat och valbart.
4. Implementera ljusläget Stearinljus, lokal statistik, kalibrering och validering enligt specifikationen. Använd DataStore för inställningar och profil, Room för sessioner. Inkludera återställning och databastester.
5. Kör på Windows med gradlew.bat :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug eller motsvarande ./gradlew på Linux. Kör :app:connectedDebugAndroidTest om en testenhet finns. Fixa fel och upprepa. Lägg SDK-sökvägar, byggresultat och signeringsnycklar i .gitignore. Behåll wrapper i Git.
6. Uppdatera README med installation och användning. Skapa HANDOVER.md med ändrade filer, kommandon, testutfall, APK-sökväg, kända begränsningar och nästa test på telefon. Vid saknad hårdvara, markera berörda testfall som ej körda. Fortsätt med allt som kan verifieras lokalt. Publicera inget externt.

## Avgränsning

Home Assistant, klappdetektering, SOS, morse och övriga gestkommandon ingår inte i första versionen. Ingen modellträning i molnet. Ett neuralt nätverk är ett senare experiment om testdata motiverar det.
