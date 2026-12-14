# Android och hårdvara

## Ljus och tillstånd

Samla händelser i en serialiserad reducerare med Av, Tänder, På, Släcker och Fel. Separera övervakning från ljusstatus. Använd CameraManager, välj bakre kamera med FLASH_INFO_AVAILABLE och registrera TorchCallback. Öppna ingen bildström. Kontrollera aktuell status innan en begäran. Om systemlampan redan är tänd, visa extern ägare och ta inte över dess timer. Koppla callback till väntande kommando, ignorera dubletter och föråldrade timerjobb via sessions-ID. Android anger ingen säker ägaridentitet. Hantera därför externa ändringar konservativt. Avsluta sessionen om systemet släcker eller kameran blir otillgänglig. Räkna inga misslyckade starter. Vid utebliven bekräftelse, kontrollera status igen och visa ett begripligt fel. Vid misslyckad släckning visa varning och hänvisa till systemets ficklampsknapp.

Använd elapsedRealtime för Session, SensorEvent.timestamp / 1 000 000 för gesttid. Schemalägg om vid ändrad deadline, verifiera tiden före alla beslut. En coroutine-timer kan försenas i vila. För en aktiv ficklampa med släckt skärm, utvärdera ett tidsbegränsat PARTIAL_WAKE_LOCK med WAKE_LOCK endast under den aktiva sessionen, med hårt tak och frigöring i alla avslut. Testa verklig släcktid. Håll aldrig processorn vaken kontinuerligt i väntan på en gest.

## Behörigheter och livscykel

- Deklarera flash och accelerometer som valfria features. Utan flash fungerar Stearinljus. Utan rörelsesensor fungerar manuell styrning. Begär CAMERA i synligt gränssnitt för ficklampan. Erbjud manuell väg till inställningar vid permanent nekande. VIBRATE bara om återkoppling används.
- Börja med Activity-läge. Stoppa dess lyssnare när vyn inte används. Släck egen lampa när appen lämnas om bakgrundsstöd är av. Behåll session vid konfigurationsbyte.
- Gör ett separat test av användarstartad övervakning. Kontrollera att den verkliga användningen uppfyller aktuella tjänstetyper och eventuell Google Play-policy. För en tillämplig kameratjänst krävs foregroundServiceType camera, FOREGROUND_SERVICE samt FOREGROUND_SERVICE_CAMERA på relevanta API-nivåer och beviljad CAMERA. Starta från synlig aktivitet och gå direkt till foreground med notis. Begär POST_NOTIFICATIONS där relevant och hantera nekande. Erbjud ”Släck” och ”Stoppa övervakning”. Stoppa frigör sensorer, egen lampa och timer. Ingen automatisk start efter boot. Använd inte en felaktig tjänstetyp för att kringgå begränsningar.
- Kontrollera getDefaultSensor(TYPE_ACCELEROMETER,true) för väckande sensor. En aktiv tjänst garanterar inte att processorn vaknar. Om sådan sensor saknas visa ”Skakning med släckt skärm kan utebli”. Saknas laglig eller teknisk väg för bakgrundsläge, behåll förgrundsläge och dokumentera det. Testa efter verklig vila. Ignorera fördröjda händelser äldre än 1 s vid tändning.
- Börja vid cirka 50 Hz och mät även 25 Hz. Använd närhetssensor för fickskydd. Blockera tändning när täckt eller när status ännu är okänd vid uppstart med sensor. Utan sensor visa begränsningen. Mörker i sig får inte blockera. Aktivera gyro endast under kalibrering eller experiment om nödvändigt.
- Avregistrera sensorer och callback, avbryt jobb och frigör resurser vid stopp. Spara inte råa sensorströmmar. Uteslut personlig profil och historik från backup och enhetsöverföring. Inget INTERNET i den distribuerade appen.

## Primärkällor för agenten

- [Sensorer och bakgrund](https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview)
- [Viloläge och väckande sensorer](https://source.android.com/docs/core/interaction/sensors/suspend-mode)
- [CameraManager](https://developer.android.com/reference/android/hardware/camera2/CameraManager)
- [Tjänstetyper](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Hålla processorn vaken](https://developer.android.com/develop/background-work/background-tasks/awake/wakelock)
