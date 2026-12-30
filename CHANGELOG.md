# Seznam změn

Verze se číslují `hlavní.vedlejší.oprava`: oprava chyby zvedá poslední číslo, nová funkce prostřední.
Text pod číslem verze se při vydání použije jako popis v Releases.

## 1.5.2 (1. 1. 2027)

**Nový ceník od 1. 1. 2027.** Zdražily všechny úkony kromě regenerace / masky / stylingu, časy se nemění.

- **Ceník je celý nový i tam, kde jste si ceny dřív upravili** v *Nastavení → Ceník a časy úkonů*. Upravené časy, názvy
  a vlastní úkony zůstanou.
- **Už objednané termíny od 1. 1. 2027 se jednou přecení** samy při prvním spuštění této verze, i v popisu události
  v kalendáři. Čas a délka zůstanou. Letošní, proběhlé a zaplacené termíny si nechají svou cenu.

**Změna ceny nebo času v Nastavení se nově promítne i do naplánovaných termínů.** Začátek termínu se nemění. Když se po
prodloužení překryje s jiným nebo zasáhne mimo pracovní dobu, aplikace ho vypíše ke kontrole. Přepočet jde spustit
i tlačítkem *Přepočítat naplánované termíny*.

## 1.5.1 (30. 12. 2026)

Lístky z Bluetooth tiskárny mají na konci dva prázdné řádky navíc, aby šly odtrhnout pod posledním řádkem bez ručního
posouvání papíru. Platí pro účtenku, QR platbu i zkušební lístek.

## 1.5.0 (30. 12. 2026)

**Statistiky** v *Nastavení → Statistiky*, po měsících a za rok:

- hodiny na klientech, počet návštěv a různých klientů,
- druhy úkonů: kolikrát se dělal střih, barvení, melír a další,
- export roku do tabulky `.xlsx` (Excel, Google Tabulky) s listy po měsících, po úkonech a se srovnáním let.

Počítají se termíny z aplikace i návštěvy načtené z historie.

## 1.4.0 (30. 12. 2026)

- **Hledání termínu od hodiny:** vedle dne *Od* jde zvolit i hodinu. Platí pro každý nabízený den, takže *Od 14:00* ukáže
  jen termíny, které začínají ve 14:00 nebo později.
- **Poslední hovor u nového termínu** se nahoře ukáže jen tehdy, když volá známý klient. Neznámé číslo se nabídne až po
  výběru času, na kartě *Nová klientka*.

## 1.3.0 (25. 12. 2026)

- **QR platba:** při placení termínu i u tržby bez termínu jde klientovi ukázat QR kód na přesnou částku. Číslo účtu se
  zadává v *Nastavení → QR platba*. Kód žádá o okamžitou platbu. Zapsat tržbu je potřeba stejně jako u hotovosti.
- **Tisk na Bluetooth tiskárně:** účtenka i QR kód k platbě jdou vytisknout rovnou na malé tiskárně s papírem 58 mm (GOOJPRT PT-210
  a podobné s příkazy ESC/POS). Tiskárna se vybírá v *Nastavení → Tiskárna účtenek*, kde je i zkušební lístek. Tisk přes telefon
  a uložení do PDF zůstává.
- **Smazání klienta z kartotéky:** ikona koše na kartě klienta. Provedené návštěvy, chemie a tržby zůstanou uložené, budoucí
  termíny se zruší i v kalendáři a SMS připomínka nepřijde. Kontakt v Google kontaktech zůstane.
- Smazaného klienta nevrátí druhý telefon ani nové načtení historie. Vrátit ho jde ručně: *Klienti* → dole *Smazaní klienti*.
- **Oprava:** karta klienta bez telefonu ukáže i jeho termíny zapsané v aplikaci.
- Počet návštěv, *nejčastěji*, *chodí zhruba každých…* a *naposledy* počítají i termíny z aplikace, ne jen načtenou historii.

Kdo má dva telefony, ať aktualizuje oba.

## 1.1.0 (25. 12. 2026)

Evidence tržeb EET 2.0, **zatím jen zkušebně**. Tržby jdou na testovací server Finanční správy a neplatí, ostrý provoz je
vypnutý. Kdo má dva telefony, ať aktualizuje oba.

- **Zaevidovat tržbu** v detailu termínu: naklikají se skutečně provedené úkony, spočítá se cena a termín se podle nich opraví.
  Částku jde ještě přepsat. Tržba jde zapsat i bez termínu.
- **Zaevidovat** se musí podržet, dokud se tlačítko celé nevybarví. Nechtěné klepnutí nic nezapíše.
- **Storno** celé částky nebo její části. Zapsaná tržba se nemaže, ani při zrušení termínu nebo obnově zálohy.
- **Tržby** (nová ikona účtenky na přehledu): denní a měsíční přehled, export pro účetní, účtenka k tisku nebo uložení do PDF.
- **Bez internetu** se tržba uloží a pošle sama později. Před limitem 48 hodin telefon upozorní.
- **Nastavení → Tržby (EET):** certifikát, údaje o provozovně, který telefon tržby eviduje.

Při úpravě termínu svítí tlačítka úkonů, které termín má, a vypínají se klepnutím jako u nového termínu.
Klávesnice už nezakrývá políčko, do kterého se píše, v nastavení ani jinde.

Certifikát se do zálohy ani na Google Disk neukládá, v novém telefonu se načítá znovu.

## 1.0.0 (22. 12. 2026)

První ostrá verze. Navazuje na testovací verze 0.1.x a instaluje se přes ně, data zůstanou.
Kdo má dva telefony, ať aktualizuje oba.

### Co aplikace umí

- **Plánování:** výběr úkonů tlačítky, výpočet ceny a délky, tři nejbližší volné termíny, mřížka na 6 měsíců dopředu,
  využití doby působení pro další klientku, úprava a zrušení termínu.
- **Přehled po týdnech** jako časová osa, státní svátky a volitelně události z dalšího kalendáře.
- **Google Kalendář:** zápis termínů, ostatní události blokují čas, kontrola a doplnění chybějících.
- **SMS:** připomínka den předem, potvrzení objednání, ruční SMS, vlastní texty.
- **Kartotéka:** historie návštěv a receptury, načtení z Google Kalendáře, kontaktů nebo souboru, převzetí naplánovaných termínů.
- **Klientka podle hovoru** a listování posledními hovory.
- **Chemie** u každé návštěvy a souhrn potřebných barev a oxidantů na týden až 3 měsíce.
- **Pracovní doba** běžná i pro konkrétní dny.
- **Ceník, časy úkonů a vlastní úkony** se mění v Nastavení, bez nové verze aplikace.
- **Záloha a synchronizace** dvou telefonů přes Google Disk, denní kopie, obnova staršího stavu a záloha do souboru.

### Známá omezení

- Google zhruba jednou za 7 dní chce znovu potvrdit přihlášení k záloze.
- Pravidla plánování (překryv v působení, koeficient barvení s melírem) a čas připomínky v aplikaci měnit nejde.
- Aplikace neřeší evidenci tržeb (EET), platby ani sklad.
