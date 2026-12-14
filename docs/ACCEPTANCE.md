# Testprotokoll

Markera varje rad med godkänd, fel eller ej körd. Anteckna telefonmodell, Android-version, appversion, väckande sensor, batterisparläge, uppmätt resultat och avvikelse. Alla rader är initialt ej körda.

| ID | Prov | Förväntat |
|---|---|---|
| 01 | En topp, två toppar med 129, 130, 650, 651 ms mellanrum med kontinuerlig provtagning | Endast 130 och 650 ger gest. Ny gest inom 1200 ms ignoreras |
| 02 | Täck sensorn och skaka, prova sedan i mörkt rum utan täckning | Första försöket blockeras. Andra kan tända |
| 03 | Tänd, vänd ned 600 ms, lyft, vänd ned 900 ms | Bara sista rörelsen släcker, även med täckt närhetssensor |
| 04 | Spara 0, 5, 37, 3600 och 3601 s, starta om | Endast 5–3600 godtas, senaste giltiga val kvar |
| 05 | 30 s med Smart Timeout, luta vid 25 s, upprepa vid 40, 55, 70 och 85 s | Deadline 45, 60, 75, 90, 90 s. Ingen återstart vid 90 |
| 06 | Starta om ljus före gammal deadline och rotera skärmen | Inget gammalt jobb släcker den nya sessionen |
| 07 | Neka kamera, starta Stearinljus, välj stilla, lås | Ingen LED. Skärminställningar återställs. Sessionen stängs |
| 08 | Öppna kamera, släck via systempanel, simulera dubbla callbacks och fel | Ingen krasch, inga dubbelräkningar eller falsk status |
| 09 | Två sessioner på 10 och 30 s, en över midnatt | Totalt 40 s, medel 20 s, korrekta dygn. Radering överlever omstart |
| 10 | Kalibrera, utvärdera med nya exempel, ångra och radera | Profilen styr endast tändning. Ingen rådata eller nätverkstrafik |
| 11 | Stoppa tjänsten via notis när ljuset är på, testa även processdöd | Resurser släpps vid stopp. Ingen dubbelräkning efter omstart |
| 12 | Lås telefonen i 15 min, prova gest och mät 30 s timeout med extern klocka | Redovisa träffar och faktisk släcktid. Mål ±1 s. Visa begränsning om det misslyckas |
| 13 | Upprepa 12 med batterisparläge, utan väckande sensor och efter omstart | Ingen dold autostart eller falskt löfte om stöd |
| 14 | Gå med telefonen i fickan 30 min, gör sedan 30 dubbelgester i handen | Föreslaget mål 0 oavsiktliga och minst 27 av 30 avsiktliga |
| 15 | Jämför två lika långa nattpass med samma telefon och inställningar, övervakning av respektive på | Redovisa skillnad i procentenheter per timme och eventuell osäkerhet |
| 16 | Nekad notis, saknad flash, saknad accelerometer, stor text och TalkBack | Fungerande reservläge och åtkomlig stoppknapp |

Automatisera gränsvärden, klocka, databas, sensoruppspelning och UI med testdubblar. Kontrollera 02, 03, 07, 08 och 11–15 även på fysisk telefon. En emulator räcker inte för slutsatser om batteri eller låst skärm.
