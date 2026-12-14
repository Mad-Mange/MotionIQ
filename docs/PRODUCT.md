# Produkt och gränssnitt

## Start

Mörk bakgrund #10141C, text #F3F6FB, mint #68E5C0 för aktiv status, varm bärnsten #FFC477 för ljusläget. Visa status med text och symbol. Minst 48 dp tryckytor, TalkBack och stöd för större text. Visa en kort introduktion med knappen ”Prova skakning” och möjlighet att hoppa över kalibrering.

Nederkant med Hem, Träna, Statistik och Inställningar. På Hem visas överst ”Skakstyrning av / redo / begränsad”, sedan en stor rund av/på-knapp med återstående tid i mitten och under den lägesväljaren Ficklampa / Stearinljus. Visa 15 s, 30 s, 1 min och Egen tid som snabbval. Visa ”+15 s” vid aktivt ljus inom tidsgränsen. Knappen ”Släck” ska alltid vara lätt att nå. Skärmrotation får inte starta om timern.

## Regler

- Standard 30 sekunder. Egen tid i minuter och sekunder, totalt 5–3600 s. Visa valideringsfel och spara endast giltigt värde. Ändringar gäller nästa tändning. Alla inställningar överlever omstart.
- Två tydliga rörelsetoppar tänder. Nästa dubbelskakning släcker. Standardkänslighet normal, föreslagna trösklar låg 15, normal 11 och hög 8 m/s² över gravitation. Valfri kort vibration först när ljuset verkligen ändrats. Skakstyrning är av tills användaren aktiverar den.
- Flip to Off är på från början. En stabil placering med skärmen nedåt i 800 ms släcker båda lägen. Kräv att telefonen först varit utanför positionen sedan tändning. En kort vändning under rörelse räcker inte. Fickskydd och AI får aldrig blockera släckning. Vid skakning för att släcka, mata därför detektorn med pocket=false.
- Smart Timeout är valbart och initialt av. När högst 5 s återstår ger avsiktlig användning 15 s extra. Första versionen räknar en ny lutning på minst 25 grader som hålls stabil i 400 ms efter minst 1 s stabilt grepp. Beräkna vinkel mellan normaliserade gravitationsvektorer med begränsad skalärprodukt. Kräv fri närhetssensor om sådan finns. Ignorera repetitiva stegrörelser, skakning, skärm nedåt och själva flimret. Nollställ referens efter varje godkänd rörelse. Visa nästa sluttid. Taket är tre gånger starttiden, högst 60 min. Även manuell +15 s följer taket och kräver en separat metod i Session. En utgången session får aldrig återupplivas.
- Vid samtidiga händelser har släckning och utgången tid företräde. Förbruka gesten så att den inte tänder igen. Lägesbyte släcker först, användaren startar sedan det andra läget.

## Candle Mode / Stearinljus

Endast på synlig skärm. Visa en varm, mjuk radial gradient med dämpad bakgrund, två långsamma oregelbundna intensitetskurvor och reglage för värme, ljus och flimmer. Erbjud helt stilla ljus. Undvik snabba blinkningar. Visa kontroller vid tryck och behåll en synlig släckknapp. Använd fönstrets ljusstyrka och keepScreenOn endast medan läget är aktivt. Återställ vid avslut, skärmlås eller när appen lämnas. Ingen kamerabehörighet behövs här. Öppna aldrig skärmen automatiskt från låst läge. I bakgrunden får enbart valt ficklampsläge reagera.

## Statistik

Visa idag, 7 dagar, 30 dagar och totalt. Visa antal tändningar, total lystid, medeltid, skakning kontra knapp, släckorsaker, antal automatiska förlängningar och separata siffror per läge. Diagram per dag med tillgänglig text. Visa tomt läge före första användning. Tillåt radering med bekräftelse.

En rad per bekräftad session med UUID, start UTC, lokal zon, läge, startkälla, starttimeout, förlängningar, varaktighet i ms och avslutsorsak. Använd monoton tid för längd och fördela lystid över lokala dygn vid midnatt. Antal räknas vid start. Uppdatera exakt en gång vid avslut. Markera oavslutade rader som avbrutna med okänd längd efter processdöd. Exkludera okända längder från medel och summa. Visa batteriförändring endast som uppmätt förändring för hela telefonen om den kan mätas meningsfullt. Hitta inte på lampans energiförbrukning.
