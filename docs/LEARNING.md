# Learn My Shake · lokal inlärning

## Vad modellen gör

Grunddetektorn hittar kandidater. Den personliga modellen avgör om en kandidat liknar ägarens avsiktliga gest. Den används bara för att tända. Standardläget fungerar utan profil. Kalibrering påverkar inte vald känslighet automatiskt.

1. Visa en övningsskärm med framsteg 1/5 och en kort animerad instruktion. Låt användaren göra fem separata dubbelskakningar. Slå inte på lampan under inspelning. Kräv två godkända toppar och tillräckligt med data. Erbjud nytt försök vid för svag signal.
2. Samla minst fem separata negativa exempel med användarens vetskap, exempelvis normal gång, ta upp mobilen, sätta sig, lägga den på bordet och rörelse i fickan. Visa varför dessa behövs. Använd helst svåra exempel som grunddetektorn också reagerar på.
3. Behåll en ringbuffert i minnet. Använd ett fönster på 1 s som slutar vid andra toppen för positiva exempel och vid kandidat eller slutmarkering för negativa. Kräv minst 20 prov och inga luckor över 200 ms. Använd samma kod vid kalibrering och drift. Förkasta ofullständiga fönster i personligt läge. Informera om uppvärmning efter start.
4. Beräkna a = abs(norm(accelerometer) − 9,81). Vektorn till PersonalShake är i ordning max(a)/30, RMS(a)/12, tid mellan toppar i ms/650 och andel prover med a över 8. Begränsa varje värde till 0–1. Vid färre än två toppar sätt intervall till 0. Utöka GestureDetector så att topparnas tider följer med händelsen. Testa att samma inspelning ger samma vektor vid båda kodvägarna.
5. Beräkna en medelvektor per klass. Godkänn endast om avståndet till den positiva är högst 0,7 och minst drygt 0,10 kortare än till den negativa. Startvärdena är hypoteser. Lagra enbart vektorer, versionsnummer, sensortyp och inställningar lokalt. Ny känslighet kräver omval av standardläge eller ny kalibrering.
6. Erbjud ”Det var ingen skakning” direkt efter en oväntad tändning. Lägg endast den uttryckligen märkta vektorn i en kandidatprofil. Behåll föregående profil för ångra. Automatisk släckning är inget bevis på fel. Visa ”Radera min profil” separat från statistik.

## Utvärdering

Kör först i skuggläge där grundregeln styr och modellen bara jämförs. Gör ett kort guidat prov med 5 nya avsiktliga och 5 vardagsrörelser. Om modellen missar fler än 1 av 5 eller felaktigt godkänner fler än grundregeln, rekommendera standardläge. Visa verkliga antal och låt användaren själv aktivera profilen. Fem prov är en start, inget tillförlitligt kvalitetsmått.

För utveckling, jämför på samma separata inspelningspass med 30 avsiktliga gester och minst 30 min vardagsaktivitet. Logga träffar, missar, falska tändningar per timme och medianfördröjning från andra toppen. Upprepa med andra handen. Håll utvärderingspass utanför träningen. Överväg ett litet lokalt neuralt nätverk först med mer märkt data och mätbar förbättring över denna baslinje.
