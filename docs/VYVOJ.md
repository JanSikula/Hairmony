# Vývoj Hairmony

## Jak probíhá změna

1. Honza popíše změnu slovně (v projektu Claude nebo v GitHub issue).
2. AI vytvoří větev a pull request. GitHub Actions spustí testy a sestaví APK.
3. Testovací APK je v **Releases** jako *Pre-release* `pr-<číslo>`, dá se nainstalovat a vyzkoušet.
4. Po schválení a sloučení (merge) do `main` vznikne ostrá verze, pokud změna zvedla číslo verze.

## Verze a vydání

- Číslo verze je jen v `gradle.properties` (`hairmony.version`). Pořadové číslo pro Android (`versionCode`) je číslo běhu
  GitHub Actions, takže každé další sestavení jde nainstalovat přes předchozí, i testovací přes ostré a naopak.
- **Nové vydání:** v PR zvedněte `hairmony.version` a do `CHANGELOG.md` přidejte oddíl `## <verze> (datum)`. Sloučením do `main`
  vznikne vydání `v<verze>` s tímto oddílem jako popisem. Bez oddílu sestavení PR skončí chybou.
- Když je vydání s tímto číslem už venku, sloučení jen spustí testy a sestavení a nic nevydá. Hodí se pro změny dokumentace.
- Testovací verze z PR se jmenuje `<verze>-pr<číslo PR>.<číslo běhu>`.
- Workflow `Sestavení APK` nepřejmenovávejte ani nezakládejte znovu jako nový soubor, číslování běhů by začalo od 1
  a aktualizace by nešla nainstalovat.

## Struktura

| Místo | Co obsahuje |
|---|---|
| `app/src/main/assets/sluzby.json` | ceník, časy úkonů, doby působení, balíčky, pracovní doba, části dne |
| `core/src/main/kotlin/cz/hairmony/core/` | `CatalogParser` (načtení ceníku), `PriceCalculator` (cena a fáze), `SlotFinder` (volné termíny), `Sms.kt` (mobilní čísla, šablony, čas připomínky) |
| `core/src/test/` | testy, běží při každé změně |
| `app/src/main/java/cz/hairmony/data/` | databáze termínů (Room), nastavení, kalendář, záloha |
| `app/src/main/java/cz/hairmony/sync/` | záloha a synchronizace přes Google Disk |
| `app/src/main/java/cz/hairmony/eet/` | evidence tržeb: databáze, certifikát, odesílání |
| `app/src/main/java/cz/hairmony/print/` | přímý tisk na Bluetooth tiskárně |
| `app/src/main/java/cz/hairmony/calls/` | číslo probíhajícího hovoru |
| `app/src/main/java/cz/hairmony/sms/` | odesílání SMS a plánování připomínek (WorkManager) |
| `app/src/main/java/cz/hairmony/ui/` | obrazovky: přehled, nový termín, výběr termínu, nastavení |

## Postup objednání a úpravy

`NewBookingScreen` (úkony) → `SlotsScreen` (čas) → `ClientPickScreen` (kartotéka / kontakty telefonu / nová
klientka). Nová klientka se zapíše do Google kontaktů přes `ContactsWriter` (oprávnění `WRITE_CONTACTS`,
účet = účet vybraného kalendáře) a do kartotéky (`ClientDao.ensureClient`). Úprava termínu (`BookingViewModel.startEdit`)
jde přes stejné obrazovky bez výběru klientky; mřížka nepočítá s upravovaným termínem a nabídne i „Ponechat
původní čas“. Uložení: `AppointmentRepository.reschedule` (nová událost v kalendáři, při změně času znovu SMS).
Přehled kreslí `DayTimeline`: fáze práce a působení v měřítku 1,6 dp za minutu, překrývající se termín ve druhé dráze.
Popis za jménem dělá `ShortLabel` (core, test `ShortLabelTest`): jen barvení / melír / střih.
Mřížka termínů (`SlotsScreen`) je `HorizontalPager` po měsících (`GRID_MONTHS` = 6), v každém měsíci `LazyColumn`.
Hodina od (`BookingViewModel.fromTime`) je filtr nad načtenou mřížkou jako části dne, termíny se kvůli ní znovu nenačítají:
`GridRow.startingFrom` (core, testy `SlotFinderTest`) platí pro každý den a vynechá části dne, které do té hodiny skončí.
Nabídku hodin dává `startHourChoices` podle pracovní doby.
Výběr úkonů: `BookingViewModel.removedFromCombo` drží smazané úkony z tlačítek (mytí, foukaná, RMS),
`toggle` při zapnutí tlačítka vrátí jeho úkony. Uložený termín (úprava, zaevidování tržby, převzetí úkonů) rozloží na tlačítka
`ComboBuilder.detect`; co tlačítka neumí (víc kusů, balayage), zůstane v `extras`.

## Klientka podle hovoru

Kód: `core/.../Calls.kt` (testy `CallsTest.kt`), `app/.../calls/CallMonitor.kt`, `data/CallerLookup.kt`,
`ui/CallerCard.kt`.

- Číslo přichází v systémovém hlášení `ACTION_PHONE_STATE_CHANGED` (`EXTRA_INCOMING_NUMBER`), podle dokumentace
  u příchozích i odchozích hovorů. Vyžaduje `READ_PHONE_STATE` a `READ_CALL_LOG`. Hlášení chodí dvakrát (s číslem
  a bez něj). Číslo je zaručené jen na začátku hovoru, proto ho `CallReceiver` ukládá hned, i když aplikace neběží.
- `READ_CALL_LOG` je u aplikací mimo Google Play omezené oprávnění, stejně jako SMS.
- `EXTRA_INCOMING_NUMBER` je označené jako zastaralé, náhrada `CallScreeningService` by ale aplikaci
  udělala výchozí službou pro rozpoznávání volajících (místo té od Samsungu). Kdyby ho Android zrušil, je to náhradní cesta.
- Ukládá se jen poslední hovor (`hovor` v SharedPreferences), nabízí se do 10 minut po zavěšení.
- Klientka se vybere sama jen tehdy, když hovor probíhal už při otevření nového termínu a číslo má jediná
  klientka. Hovor, který začne až při zadávání, se jen nabídne, aby termín nedostala jiná klientka.
- Číslo bez klientky `loadCallers` zahodí: nová klientka se zadává až po výběru času (`ClientPickScreen`, `RecentCallsSection`).
- `TakeoverBuilder`: poslední minulá návštěva z termínů aplikace i z kartotéky. Návštěva jen se zkratkou se převede
  přes `CodeMigration`; délka vlasů se vezme z naposledy zapsaného termínu klientky.

Seznam klientek (`ui/RecentCallsCard.kt`) listuje posledními hovory. `CallLogReader` čte systémový seznam hovorů
(stejné oprávnění `READ_CALL_LOG`), `RecentCalls.list` (core, testy `RecentCallsTest`) nechá každé číslo jednou
a dopředu dá probíhající hovor, který v seznamu ještě není. Nic se neukládá.
Stejné listování (`RecentCallsSection`) je i u nové klientky v `ClientPickScreen`, liší se jen tlačítko u nálezu.
Známé jméno je `CallLog.Calls.CACHED_NAME` (jméno z kontaktů, které k hovoru uložil telefon), aplikace tak nepotřebuje
oprávnění číst kontakty. Kartu zakládá `ClientCards.ensure`: existující kartě stejného jména bez telefonu číslo doplní
a přesune pod něj chemii jejích návštěv (klíč chemie je telefon, jinak jméno).

## Přehled po týdnech a kalendář navíc

- `HomeScreen` je `HorizontalPager` po týdnech. Číslo stránky dává `Weeks` (core, testy `WeeksTest`) od pevného data.
  Stav (`HomeState`) drží `HairmonyRoot`; po 10 minutách na pozadí nebo změně dne se vrátí na aktuální týden.
- Události z kalendářů se čtou pro zobrazený týden a oba sousední, znovu při každém návratu do aplikace.
- Kalendář navíc (`AppSettings.extraCalendarId`, `extraCalendarShown`): `CalendarRepository.extraEntries` jen čte,
  události přes víc dní dělí `DayPieces`. `DayTimeline` je kreslí ve vlastním sloupci vpravo (`Lanes`). Zápis vždy používá
  jen `calendarId`. Číslo kalendáře platí jen pro daný telefon, zálohuje se jeho účet a název.
- Okno termínu je společné pro přehled i kartu klientky (`ui/AppointmentDialog.kt`). `bookingReturn` v `MainActivity`
  určuje, kam se vrátit po úpravě.

Přehled *Chemie na období* je také `HorizontalPager`. Stránky určuje `ChemPaging` (core, testy `ChemPeriodsTest`): týdny podle
`Weeks`, 1 až 3 měsíce od dne, který byl při přepnutí první zobrazený. Období, odscrollování a načtené plány drží
`ChemPlanState` v `HairmonyRoot`, takže přežijí zápis chemie; nové otevření z přehledu začne příštím týdnem.

## Nastavení, ceník a běžný týden

- `ui/SettingsScreen.kt` je nabídka (`SettingsSection`) a společné prvky, části jsou v `SettingsSections.kt`, `DataSettings.kt`,
  `PriceListSettings.kt`, `WeekHoursSettings.kt` a `SyncSettings.kt`. Upozornění na přehledu otevírají rovnou svou část.
- **Ceník** drží `CatalogStore`: základ ze `sluzby.json` a přes něj úpravy z Nastavení (`CatalogEdits` v core, testy
  `CatalogEditsTest`). Ukládají se jen upravené položky, klíč `ukon:<id>` (celý úkon jako JSON) a `doba:<1–7>` (den v týdnu).
  Změna v `sluzby.json` se tak v telefonu projeví jen u položek, které v Nastavení nikdo nezměnil.
- Ceny ve verzi 10 platí od 1. 1. 2027. Datum platnosti aplikace nezná, nové ceny začnou platit instalací verze.
- **Termíny drží krok s ceníkem:** cena i fáze termínu jsou uložené v databázi, mění je `PriceUpdate` (testy `PriceUpdateTest`).
  - `recalculate` po uložení úkonu v Nastavení přepočítá cenu i délku budoucích nezaplacených termínů. Spouští ho jen
    telefon, kde se ceník změnil, druhý převezme hotové termíny (jinak by si navzájem přepisovaly události). Na překryv
    ani přesah pracovní doby po prodloužení schválně neupozorňuje (přání majitele).
  - `runOnce` při spuštění verze 1.5.2 jednou vrátí upravené ceny na ceny z `sluzby.json` (`CatalogEdits.basePrices`) a přecení
    termíny ode dne `VALID_FROM`. Značka `cenik:platiOd` je mezi úpravami ceníku, takže se synchronizuje a druhý telefon
    později zadané ceny nepřepíše. Přecenění si každý telefon pamatuje zvlášť (`AppSettings.repricedFrom`), protože
    opravuje popisy svých událostí. Při dalším zdražení se posune `VALID_FROM`.
- Klávesnici řeší `imePadding` jednou v kořeni aplikace (`MainActivity`), na obrazovkách ho nepřidávejte.
- Ceník se za běhu mění, proto se nikde nesmí držet kopie: `container.catalog.current`, na obrazovkách `flow`.
- Vlastní úkony mají ID `vlastni_…`. Nejdou smazat, jen skrýt (`Service.hidden`), protože na ně odkazují uložené termíny.
  Do součtů chemie se nepočítají, druh chemie se určuje podle ID úkonů ze `sluzby.json`.
- Upravený den v týdnu má obecné části dne (`DaySchedule.generalParts`), stejně jako výjimka pro konkrétní den.

## Jak se počítá termín

Každý úkon = práce (kadeřnice obsazená) a případně působení (kadeřnice volná).
Balíček „Barvení komplet, krátké“ dá fáze `práce 20 · působení 30 · práce 25`.
Sousední fáze stejného druhu se slučují, nulové (maska, styling) se vynechají.
U melíru barevného se cena i čas násobí počtem alobalů, působení se počítá jednou.
Dobarvení odrostů, melír blond, dobarvení melíru i barevný melír mají 30 min působení (podle tabulky úkonů, od ceníku verze 9).
U hodinových úkonů (společenský účes) se cena počítá ze zadaných minut.

`SlotFinder` zkouší začátky po 15 minutách a navíc přesně v okamžiku, kdy jiné klientce začíná
působení. Termín projde, když:

- celý leží v jednom úseku pracovní doby (nepřesahuje oběd ani konec dne),
- jeho práce se nepřekrývá s prací jiné klientky; výjimka: když jeden z termínů začíná v působení
  druhého (ne dřív), smí se jejich práce překrývat celkem nejvýš o `pravidla.prekryv_v_pusobeni.max_procent_prace`
  (20 %) práce pozdějšího termínu (`Rules.waitOverlapPct`, testy v `SlotFinderTest`),
- v salonu nejsou současně víc než 2 klientky,
- nepřekrývá se s blokovanou událostí v kalendáři.

### Pracovní doba pro konkrétní dny

`DaySchedule` (core, `WorkHours.kt`, testy `WorkHoursTest`) spojuje běžný týden (`WeekSchedule`, ceník s úpravami z Nastavení)
s výjimkami podle data. Výjimka nahrazuje celý den, prázdný seznam = zavřeno. `SlotFinder` dostane výjimky
při vytvoření (`BookingViewModel.loadGrid`). Změněný den má obecné části dne (dopoledne do 12, odpoledne do 17,
večer), aby se žádný začátek mimo obvyklou dobu neztratil z mřížky.
Výjimky drží `WorkHoursStore` ve vlastním souboru předvoleb `work_hours` (`datum → 07:00-12:00,13:00-15:30`),
ne v databázi, takže není potřeba migrace. Synchronizují se a jsou v ruční záloze i v záloze Google.
Svátky (`DaySchedule.holidays`) znamenají zavřeno, výjimka má přednost. `CzechHolidays` je počítá podle zákona
(testy `HolidaysTest`), `HolidayStore` k nim přidá státní svátky z Google kalendáře *Svátky v Česku*
(jen události s popisem „Státní svátek“ / „Public holiday“, aby významný den omylem nezavřel den).
Obrazovka: `ui/WorkHoursScreen.kt`. Uložení doby shodné s obvyklou výjimku zruší.

## SMS připomínky

- Kontrola běží každý den v 16:00 a pojistně zhruba každou hodinu (Samsung může běh odložit).
- Připomínka se posílá jen den před termínem (od 16:00 do půlnoci). Termín domluvený po 16:00
  na zítřek dostane připomínku hned. Na termín na dnešek se připomínka neposílá.
- Odeslaná připomínka se u termínu označí, takže nikdy neodejde dvakrát.
- Česká čísla začínající 6 nebo 7 jsou mobilní, ostatní (2–5, 8, 9) se přeskočí.
  Zahraniční čísla se považují za mobilní.

- Výchozí texty mají bez diakritiky nejvýš 160 znaků (jedna SMS), hlídá to `SmsTest`. Nezměněný výchozí text
  starší verze se nahradí novým (`SmsTemplates.savedOr`), vlastní text zůstane.

## Oprávnění

- Kalendář (`READ/WRITE_CALENDAR`) a SMS (`SEND_SMS`) se žádají zvlášť, každé má na přehledu
  vlastní kartu a tlačítko (`ui/Permissions.kt`, `rememberPermissionRequest`). Odmítnutí jednoho
  neblokuje druhé.
- Aplikace se instaluje mimo Google Play, proto Android (od verze 13) bere SMS jako „omezené nastavení“
  a systémový dotaz jen zablokuje. Když se Android už nezeptá (zamítnuto natrvalo nebo omezené
  nastavení), aplikace ukáže návod a otevře nastavení aplikace:
  ⋮ → Povolit omezená nastavení → Oprávnění → SMS → Povolit.
- Oznámení (`POST_NOTIFICATIONS`) slouží jen pro neodeslané tržby, žádá se v *Nastavení → Tržby (EET)*.
- Zařízení v okolí (`BLUETOOTH_CONNECT`, od Androidu 12) slouží jen pro tisk, žádá se v *Nastavení → Tiskárna účtenek*.
- Stav oprávnění se načte znovu po každém návratu do aplikace.

## Historie klientek (import z Googlu)

Kód: `core/.../History.kt` (převod, testy v `HistoryTest.kt`), `app/.../data/Clients.kt` (tabulky),
`HistoryImporter.kt`, obrazovky `ui/ClientsScreen.kt`. Kadeřnice vybere v Nastavení dva soubory
najednou: export kalendáře (`.ics`) a export kontaktů (Google CSV). Kartotéka se pokaždé celá nahradí,
termíny z aplikace se nemění. Klientská data patří jen do telefonu, do repozitáře se nikdy necommitují
(testy používají smyšlená jména).

**Zkratky v kalendáři.** Událost začíná zkratkou velkými písmeny, každé písmeno je úkon:

| Písmeno | Úkon | ID v ceníku |
|---|---|---|
| S | střih | `strih` |
| B | barvení | `barveni` |
| M | melír | `melir_blond` |
| F | foukaná | `foukana` |
| V | vodová | `vodova` |
| T | trvalá | `trvala` |
| U | účes | `spolecensky_uces` |
| P | přeliv | `barveni` |
| Ž | žehlení | `styling` |

Opakované písmeno = víc lidí (`SS Novákovi` = dva střihy). Zkratka s jiným písmenem (UZV, DOD, RTG…)
je osobní událost a přeskočí se, stejně jako události, které zapsala sama aplikace.
V jedné události může být víc klientek: `BMS Nováková, 16:30 S Dvořáková` (čas odděluje další klientku,
zkratka po čase může být i malým písmem) nebo `MB Malá BS Velká`.

**Přiřazení ke kontaktu.** Podle telefonu v názvu, jinak podle jména (bez diakritiky). Příjmení musí sedět
celé a nesmí to být běžné křestní jméno (Marie, Jana). Mezi kontakty se stejným příjmením rozhodne křestní
jméno, iniciála (`Příkladová B` = Bohdana, `Příkladová Vl` = Vladimíra) nebo domácí jméno (Alča = Alena, Ivča =
Iva). Když křestní jméno v kalendáři odporuje kontaktu (`Ukázková Jana` × Hana Ukázková), nepřiřadí se.
Jen příjmení a jediný kontakt → přiřadí se. Rodina (`Vzorovi`) → jediný kontakt s tím příjmením.
Jinak rozhodne záznam v poznámce kontaktu do 3 dnů od návštěvy, a když ani to ne, návštěva zůstane pod
jménem z kalendáře („jen z kalendáře“). Duplicitní kontakty se slučují podle telefonu (platí delší poznámka).
Přehled párování je v `ImportReport.names` (stav `MatchStatus`). Když se celý text z kalendáře i se závorkou
(`Vzorová (babička od Evy)`) shoduje s názvem jediného kontaktu, přiřadí se rovnou. Iniciála může být
i na konci (`Vzorová A`) a víc shodných slov (dvě příjmení, celé jméno) má přednost.

**Soubor kartotéky (`.json`).** `core/.../KartotekaFile.kt` (testy `KartotekaFileTest.kt`). Připravený soubor
s už spárovanými klientkami a návštěvami. Aplikace nic nepáruje, jen převezme data (`HistoryImporter` ho pozná
podle obsahu a musí být vybraný samostatně). Formát:

```json
{ "format": "hairmony-kartoteka", "verze": 1,
  "klientky": [{ "id": 1, "jmeno": "…", "telefon": "+420…", "poznamka": "celá poznámka kontaktu",
                 "zaznamy": [{ "datum": "2025-04-07", "dalsi_data": [], "text": "receptura" }] }],
  "navstevy": [{ "klientka": 1, "zacatek": "2025-04-07T08:00", "delka_min": 120, "zkratka": "BS",
                 "ukony": ["barveni", "strih"], "popis": "Barvení, střih",
                 "zaznam_v_kalendari": "BS Nováková A", "receptura": null }] }
```

Budoucí návštěvy ze souboru se pak převezmou jako termíny stejně jako u importu z Googlu. Naplánovaná
návštěva může mít `"narocnost": "krátké"` (krátké / polodlouhé / dlouhé) a `"polozky": [{"id": "strih",
"pocet": 1, "min": null}]` (zkontrolované úkony z ceníku). Převzetí (`FutureMigration`) je pak použije
pro výpočet délky a ceny; bez nich se úkony odvodí ze zkratky a vlasy jsou polodlouhé (DB verze 5,
`MIGRATION_4_5`). Popis úkonů dělá `ItemsLabel` (název balíčku, když úkony přesně odpovídají). Návštěva může mít i pole `chemie`
(viz níže).

## Chemie

Kód: `core/.../Chemistry.kt` (testy `ChemistryTest.kt`), tabulka `app/.../data/Chemistry.kt` (DB verze 3,
`MIGRATION_2_3`), obrazovky `ui/ChemistryScreens.kt`.

- Řádek chemie (`ChemRow`): kód barvy, gramy, minuty, druh (`ChemType`: barva / melír / trvalá),
  oxidant v % a v gramech.
- Návštěva se pozná podle klientky (`ChemKeys.clientKey` = sjednocený telefon, jinak jméno) a začátku.
  Chemie tak zůstane po novém načtení kartotéky i po převzetí termínu do aplikace. Smazání kartotéky
  chemii nemaže. Ruční záloha (`Backup`) chemii obsahuje.
- Druh chemie podle úkonu: `barveni`, `dobarveni_odrostu` → barva; `melir_*`, `dobarveni_meliru`,
  `balayage` → melír; `trvala` → trvalá.
- `ChemistryPlanner.plan`: pro každý termín v období a každý druh chemie z jeho úkonů vezme chemii
  toho druhu z poslední dřívější návštěvy klientky. Součty po kódu (bez mezer, čárka = tečka) a oxidant
  po síle.
- `RecipeParser`: návrh řádků z volného textu receptury (`6/00+6/71 40g + 60g 6%`). Společné množství
  se dělí rovným dílem, oxidant poměrem. Jen pro přípravu importu, výsledek se ručně kontroluje.

Ve souboru kartotéky je chemie u návštěvy:

```json
"chemie": [{ "barva": "6/00", "mnozstvi": 20, "cas_min": 35, "chemie": "barva",
             "oxidant_pct": 6, "oxidant_g": 30, "poznamka": "na 2x" }]
```

Import nahradí chemii jen u návštěv, které ji v souboru mají. Řádek chemie má i volnou poznámku
(DB verze 4, `MIGRATION_3_4`). Množství může být 0 (např. trvalá, kde se gramy nepíšou).
Návštěva „jen z poznámky“ (chemie z poznámky kontaktu, v kalendáři nic) má v souboru délku 0 a čas 0:00;
karta klientky u ní čas neukazuje.
Naplno (odhad, podle receptury) se páruje jen od `HistoryBuilder.FULL_MATCHING_FROM` (1. 1. 2025).
Starší návštěvy dostanou kontakt jen při jednoznačné shodě (telefon, jméno + příjmení, jediný kontakt
s příjmením, rodina), jinak zůstanou pod jménem z kalendáře. Přehled pro novější je v `ImportReport.recentNames`.

**Poznámky v kontaktech.** Řádek začínající celým datem (`31.7.2019`, `19/2/2020`, `13. 4. 2018`) začíná nový
záznam, text pod ním je receptura. Víc dat za sebou bez textu patří ke stejnému záznamu. Receptura se ukáže
u návštěvy ze stejného dne (nebo do 3 dnů), ostatní záznamy jsou v kartě jako „Další poznámky“.
Do kartotéky se dostanou kontakty s návštěvou nebo s kadeřnickou poznámkou (gramy, %, barvení…).

### Převzetí naplánovaných termínů

`FutureMigration` (app) vezme budoucí návštěvy z importované historie a uloží je přes
`AppointmentRepository.create`, tedy stejně jako termín z aplikace (zápis do kalendáře, SMS připomínka).
Začátek zůstává, úkony určí `CodeMigration` (core, testy `CodeMigrationTest`): zkratka shodná s balíčkem
→ balíček (S Střih komplet, BS Barvení se střihem komplet, B Barvení komplet, TS Trvalá se střihem komplet,
F Foukaná komplet), jinak barva/melír/trvalá → mytí (+ maska) → střih → foukaná/vodová → styling;
další písmeno S = další člověk (mytí, střih, foukaná). Délka vlasů polodlouhé. Převzatá návštěva se
z historie smaže a termín se stejným začátkem a jménem se nevytvoří dvakrát.

### Termíny aplikace na kartě klienta

Termín nemá číslo karty, jen jméno a telefon. Kartu k němu najde `CardMatcher` (core, testy `ClientVisitsTest`), používá ho karta
klienta i souhrny v seznamu (`ClientCards.summaries`). Interval návštěv počítá `VisitStats` z posledních 8 návštěv.

### Smazání klienta

`ClientCards.delete` kartu jen označí (`Client.deletedAt`, DB verze 9, `MIGRATION_8_9`) a zruší budoucí termíny přes
`AppointmentRepository.cancel`. Testy `DeleteClientTest`.

- Dotazy v `ClientDao` vracejí jen živé karty, kromě `byId`, `withPhone`, `count` a `deleted`. Statistiky smazané
  klienty počítají: jejich návštěvy jsou dál v `history_visits` a minulé termíny v `appointments`.
- Kdo je kdo, určuje `ChemKeys.samePerson` (jméno i telefon). Samotný telefon nestačí, sdílí ho rodina.
- **Synchronizace:** smazaný klient je vlastní druh záznamu `smazanyKlient` s celou kartou, záznam `klientka` zmizí. Verze před
  1.3.0 tak kartu prostě smaže a historii převezme po aktualizaci. `SyncData.dropReturned` odstraní kartu, kterou poslal telefon,
  jenž o smazání ještě nevěděl.
- **Import:** `ClientDao.replaceAll` smazané karty nechá a stejné klienty ze souboru přeskočí (`ImportReport.skippedDeleted`).
- **Google kontakty** aplikace sama nečte a má do nich jen právo zápisu, kontakt proto zůstává.
- Nový termín nebo karta pod stejným jménem a číslem smazaného klienta vrátí (`ClientDao.ensureClient`).

### Synchronizace s kalendářem a mazání

Zdrojem pravdy je aplikace, kalendář je její kopie. `AppointmentRepository.syncCalendar` (při otevření
přehledu a tlačítkem v Nastavení) projde budoucí termíny: chybějící událost zapíše, událost v jiném
kalendáři smaže a zapíše do vybraného. Chyba zápisu (`insertEvent` hlásí důvod: chybí povolení, není
vybraný kalendář, kalendář zápis odmítl) se ukáže v Nastavení. `deleteAll` smaže termíny i jejich události,
navíc všechny události se značkou aplikace ve vybraném kalendáři. `ClientDao.clearAll` smaže kartotéku i se smazanými klienty.

### Termíny zapsané v kalendáři mimo aplikaci

`CalendarRepository.otherEvents` čte z vybraného kalendáře události bez značky aplikace. Přehled (`HomeScreen`)
z nich ukáže ty, které `TitleParser` pozná jako návštěvu, osobní události ne.
Nemají SMS připomínku ani cenu, mění se jen v Google Kalendáři. Takto se do aplikace dostaly
termíny naplánované ve starém kalendáři (import souboru .ics do nového kalendáře).

## Tržby (EET 2.0)

Kód: `core/.../EetMessage.kt` (zpráva a podpis), `EetResponse.kt`, `EetSales.kt` (storna, limity, přehledy, CSV, účtenka),
`EetCertificate.kt`; `app/.../eet/` a obrazovky `ui/EetScreen.kt`, `EetDialogs.kt`, `EetSettings.kt`. Testy `EetMessageTest`,
`EetSalesTest`, `EetServiceTest`, `TwoPhonesTest`.

Podklady: [dokumenty pro vývojáře](https://eet.gov.cz/cs/pro-vyvojare/dokumenty-ke-stazeni), popis rozhraní v1.2b
(16. 12. 2026), XSD a WSDL 4.1. XSD je i v `core/src/test/resources/eet/` a testy proti němu zprávu kontrolují.

- **Ostrý provoz je vypnutý** konstantou `EetEnvironment.LIVE_ALLOWED = false`. Přepínač je pak zašedlý, `EetProfile.environment` vrací
  vždy test a `EetClient` ostrou adresu odmítne. Zapnutí je samostatná změna, rozhoduje o ní Honza. Předtím je potřeba vyzkoušet
  aplikaci na skutečném telefonu a mít ostrý certifikát a číslo provozovny z portálu MOJE daně.
- **Zpráva:** SOAP podepsaný podle WS-Security (jen `Body`, exc-c14n, RSA-SHA256). Data jsou `eic_popl`, `id_jednotky`, `id_pokl`,
  `porad_cis`, `dat_trzby`, `celk_trzba`. BKP a PKP ze staré EET už neexistují, dokladem o přijetí je POK (z testu končí `-ff`).
- **Limit:** odeslat bezodkladně, nejpozději do 48 hodin od tržby; povinnost trvá i potom. Při opakování se mění UUID a čas odeslání,
  `prvni_zaslani` je `false`, data zůstávají stejná. `HttpURLConnection` by po výpadku zprávu tiše zopakoval sám, proto
  `setFixedLengthStreamingMode`.
- **Zaplacení termínu:** `PaymentScreen` používá stejný výběr úkonů jako nový termín (`ServicesPicker`, `BookingViewModel.startPay`).
  `VisitPayment` při změně úkonů nejdřív opraví termín (`reschedule` na stejný čas), pak zapíše tržbu. Když tržbu zapsat nejde
  (chybí certifikát, eviduje jiný telefon), termín se nemění. Beze změny úkonů se termín neukládá a platí jeho původní cena.
- **Zaevidovat** je `HoldButton`: tržba nejde smazat, proto se tlačítko drží 1,2 s. Čas se měří přímo, ne animací, kterou jde
  v telefonu vypnout (`HoldButtonTest`).
- **Účtenka** (`Receipt.html`) má nejvýš 48 mm, tolik potiskne tiskárna s papírem 58 mm. Velikost papíru určuje tisková služba telefonu.
- **Storno** je samostatná záporná tržba s vlastním číslem, vazbu na původní zná jen aplikace (`stornoOf`).
- **Číslo tržby** `T2026-00001`, ostrá řada je bez `T`. Číslo jednotky má aspoň 2 číslice a končí 1 až 4, jinak úřad pošle varování 6.
- **Databáze:** `eet_sales` (DB verze 8, `MIGRATION_7_8`). DAO schválně nemá mazání. Slučování (`EetSales.merge`) jde jen dopředu,
  takže zaevidovaná tržba se synchronizací ani obnovou nevrátí mezi neodeslané.
- **Synchronizace:** druhy `trzba` a `eet` (`telefon`, `provozovna`). Telefon pro tržby schválně není druh `telefon`, verze 1.0 by
  ho vzala jako telefon pro SMS. Tržby zapisuje i odesílá jen `DeviceStore.eetDevice`, i bez synchronizace.
- **Certifikát:** `AndroidEetKeys` uloží klíč do AndroidKeyStore, odkud nejde vyčíst a systém ho nezálohuje. Soubor `.p12` ani heslo
  se neukládají, heslo nesmí ani do `rememberSaveable`. **Nikdy je nepřidávejte do `SyncData`.**
- **Odesílání:** hned po zápisu, pak `EetWorker` po připojení a pojistně každou hodinu (bez podmínky internetu, aby upozornil i offline).
  Chyby -1 a 8 jsou dočasné, ostatní znamenají odmítnutí a zkusí se znovu až po 6 hodinách nebo ručně. Meze upozornění má `EetDeadline`.
- **Zkoušení:** veřejné testovací certifikáty jsou v `CAEET_Playground_2026_v1.zip` na webu EET. Do repozitáře nepatří, testy si
  vyrábějí vlastní přes `keytool`. Testovací server má odstávku ve čtvrtek 20:00 až pátek 6:00.

## QR platba

Kód: `core/.../QrPayment.kt` (číslo účtu, text platby, matice QR kódu, testy `QrPaymentTest`), `ui/QrPaymentUi.kt`
(tlačítko, okno s kódem, nastavení).

- **Formát:** SPD 1.0 podle [standardu ČBA 1.2](https://qr-platba.cz/wp-content/uploads/1645-standard-qr-v1-2-cerven-2021.pdf).
  Posílá se `ACC`, `AM`, `CC`, `PT:IP` (žádost o okamžitou platbu, když ji banka plátce umí) a `MSG` s datem. Text je bez
  diakritiky a velkými písmeny, kód je pak menší. Jméno klientky v něm schválně není.
- **Číslo účtu** (`AppSettings.paymentAccount`) se ukládá jen celé a s platnými kontrolními číslicemi (modulo 11, u IBAN mod 97).
  Do zálohy jde až po prvním zadání (`toMap`), aby ho druhý telefon po aktualizaci nepřepsal prázdným.
- **Tlačítko `QrPaymentButton`** bere částku v haléřích z políčka na `PaymentScreen` a v `SaleDialog`, takže platí konečná částka.
  Funguje i v telefonu, který tržby neeviduje. Aplikace nepozná, jestli peníze přišly.
- **EET:** zákon č. 180/2026 Sb. bere platbu převodem při osobním kontaktu nebo v provozovně jako kontaktní (§ 6), eviduje se tedy
  jako hotovost. Uskutečněná je už vydáním příkazu, když předchází přijetí peněz (§ 16 odst. 2 písm. b). Způsob platby
  se úřadu neposílá (§ 17), datová zpráva je stejná.
- Knihovna ZXing (`com.google.zxing:core`) jen vytváří matici, v testech ji i čte zpátky.

## Tisk na Bluetooth tiskárně

Kód: `core/.../EscPos.kt` (příkazy a posílání, testy `EscPosTest`), `app/.../print/ReceiptImage.kt` (kreslení lístků),
`ReceiptPrinter.kt` (spojení, výběr, hlášky, testy `ReceiptPrinterTest`), `ui/PrinterSettings.kt`. Cílová tiskárna je GOOJPRT PT-210:
384 bodů na řádek, 203 DPI, ESC/POS. Majitel na ní tiskne.

- **Obsah účtenky** je společný v `Receipt.content`, používá ho HTML pro tisk systému i obrázek pro tiskárnu. Nový údaj přidejte tam
  a do obou vzhledů.
- **Všechno se tiskne jako obrázek** (`GS v 0`, pruhy po 64 řádcích), i text a QR kód. Nezáleží tak na znakové sadě tiskárny.
- **Tempo:** 256 bajtů a 20 ms pauza, tedy pomaleji, než tiskárna tiskne. Tiskárna neumí posílání zastavit, při zaplněné paměti by
  kus chyběl. Když na papíru části chybí, zvyšte `EscPosSender.CHUNK_MS`.
- **Konec lístku:** dva prázdné řádky (`ReceiptImage.TEAR_SPACE`) jsou přímo v obrázku a za ním jde ještě posun `EscPos.FEED`. Když se
  lístek trhá v textu nebo zbývá moc papíru, upravte `TEAR_SPACE` (8 bodů = 1 mm).
- **Papír** se zjišťuje dotazem `DLE EOT 4`. Když tiskárna do 0,4 s neodpoví, tiskne se dál.
- **Spojení** je klasické Bluetooth, profil SPP, nejdřív šifrované a pak bez šifrování. Páruje se v nastavení telefonu, aplikace
  zařízení nehledá, proto nepotřebuje polohu ani `BLUETOOTH_SCAN`. BLE se nepoužívá.
- **Vybraná tiskárna** je v předvolbách `printer`, které se nezálohují ani nesynchronizují.
- Náhledy lístků uloží `NAHLEDY=/složka ./gradlew :app:testDebugUnitTest --tests '*ReceiptPrinterTest'`.

## Statistiky

Kód: `core/.../Statistics.kt` (výpočet), `StatisticsExport.kt` (obsah sešitu), `Xlsx.kt` (zápis `.xlsx` bez knihovny), testy
`StatisticsTest`. Data načítá `data/StatisticsLoader.kt` (test `StatisticsLoaderTest`), obrazovka `ui/StatisticsScreen.kt`.

- Nic se neukládá, vše se počítá při otevření z `appointments` a `history_visits`. Stejný klient a začátek v obou = jedna
  návštěva, platí termín z aplikace. Hotové je to, co už začalo.
- Hodiny jsou sjednocení návštěv v čase (`Statistics.coveredMinutes`), překryv se počítá jednou.
- Práce bez působení je součet fází `W`. U návštěv z kartotéky s barvením nebo melírem se neví (`null`), pak chybí za celé
  období. Odhad „délka bez působení z ceníku“ vycházel na skutečných datech i delší než čas v salonu, proto tu není.
- Druhy úkonů určuje `ServiceGroup`. Nový úkon v `sluzby.json` je potřeba zařadit, hlídá to test. Vlastní úkony jsou *Ostatní*.

## Záloha a synchronizace mezi telefony

Kód: `core/.../Sync.kt` (slučování, testy `SyncTest`), `app/.../sync/` (testy v `app/src/test/.../sync/`,
`./gradlew :app:testDebugUnitTest`), obrazovka `ui/SyncSettings.kt`.

- **Úložiště:** skrytá složka aplikace na Google Disku (`drive.appdata`). Každý telefon zapisuje jen svůj soubor
  `telefon-<id>` s celým stavem (JSON, gzip) a soubory ostatních jen čte, takže se nemůžou navzájem přepsat.
- **Slučování:** záznam = termín, klientka i s návštěvami a poznámkami, chemie jedné návštěvy, den pracovní doby, jedno
  nastavení. Změny se nehlásí z jednotlivých míst aplikace: `SyncEngine.detect` porovná data s otisky z minula (`sync_marks`),
  takže nová funkce, která zapisuje do databáze, se synchronizuje sama. **Nový sloupec nebo tabulku je ale potřeba přidat do
  `SyncData`.** U záznamu platí nejnovější změna, smazání se pamatuje. Odeslaná SMS zůstane odeslaná.
- **Ceník, běžný týden a vybrané kalendáře** jsou druh záznamu `konfigurace` (`SyncData.CONFIG`). Starší verze aplikace ho přeskočí
  a po aktualizaci převezme. Nové nastavení proto přidávejte sem, ne do `nastaveni`: tam by si ho starší verze zapamatovala
  jako smazané. Kalendář se ukládá jako `účet|název` a použije se jen v telefonu, kde ještě žádný vybraný není
  (`AppContainer.adoptCalendars`). Obnova kopie z doby před úpravou ceníku vrátí i tehdejší ceník.
- **Spouštění:** `SyncWorker.soon` 3 s po změně, každých 15 minut na pozadí, každých 30 s v otevřené aplikaci a před odesláním připomínek.
- **SMS:** připomínky posílá jen telefon `DeviceStore.smsDevice` (první připojený, jde přepnout).
- **Kalendář:** událost zapisuje telefon, který termín uložil (`Appointment.calendarDevice`), ostatní si ji najdou podle značky
  `[Hairmony #uid]` v popisu. `calendarEventId` platí jen v jednom telefonu a nesynchronizuje se. Když termín převezme jiný
  telefon, původní svou událost smaže (`pending_event_deletes`).
- **Nový telefon:** označení telefonu (předvolby `sync`) se nezálohuje přes Google ani nepřenáší (`res/xml/zaloha_*.xml`).
  Databáze přenesená odjinud svá čísla událostí zapomene (`SyncData.ensureOwnDatabase`).
- **Kopie:** `zaloha-<datum>-…` jednou denně před první změnou, navíc před obnovou, hromadným smazáním a nahrazením dat.

**Google Cloud (jednorázově, nastavuje Honza).** Projekt `Hairmony` se zapnutým Google Drive API a klientem OAuth typu Android:
balíček `cz.hairmony`, SHA-1 podpisového klíče `5F:40:BB:E4:A7:E1:48:D7:7D:6A:B5:41:FC:88:6E:6D:03:92:EC:C2`. V aplikaci žádný
klíč není. Bez stejného podpisu (např. místní sestavení) přihlášení nefunguje. V režimu *Testing* se smí přihlásit jen účty
z *Test users* a souhlas podle Googlu platí 7 dní, pak ho aplikace chce potvrdit znovu. Publikování (*Publish app*) bylo
v prosinci 2026 v konzoli zašedlé.

## Sestavení (GitHub Actions)

APK se doručuje přes Releases. Kopie v *Artifacts* je jen pomocná (drží se 7 dní) a její selhání
(např. vyčerpaná kvóta úložiště) sestavení nezastaví.

## Podpisový klíč (jednorázové nastavení)

Android dovolí nainstalovat aktualizaci jen tehdy, když je podepsaná stejným klíčem jako
předchozí verze. Klíč je uložený v tajných proměnných repozitáře
(*Settings → Secrets and variables → Actions → New repository secret*):

| Název | Obsah |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | soubor s klíčem převedený do textu (base64) |
| `SIGNING_STORE_PASSWORD` | heslo |
| `SIGNING_KEY_ALIAS` | `hairmony` |
| `SIGNING_KEY_PASSWORD` | heslo (stejné) |

Klíč je nastavený (prosinec 2026). Kdyby proměnné chyběly, testovací verze z PR se podepíše
dočasným klíčem, ale ostrá verze z `main` se nevydá vůbec, aby se do telefonu nedostalo APK,
přes které nepůjde další aktualizace.
**Klíč nikdy neztraťte a nesdílejte.** Záloha klíče je ve složce projektu `hairmony/podpisovy-klic/`.

## Omezení a možné další kroky

- V aplikaci nejde měnit pravidla (překryv v působení, koeficient barvení s melírem, čas připomínky, balíčky), jsou v `sluzby.json`.
- Karta klientky jde založit a jde u ní zapsat chemie. Upravit v ní jméno, poznámky nebo starší návštěvy zatím nejde.
- Tržby (EET) běží jen proti testovacímu prostředí.
- Nápady ze zadání, které hotové nejsou: sklad s fotkou regálu.

## Barvení s melírem a pořadí úkonů

- Pravidlo `pravidla.barveni_s_melirem` v `sluzby.json` (`ColorMelirRule`): když jdou úkony z
  `ukony_s_koeficientem` (barvení, dobarvení odrostů, melír blond, dobarvení melíru, balayage) a
  `ukony_bez_koeficientu` (melír barevný) v termínu za sebou, `PriceCalculator` je sloučí do jedné práce
  a jednoho působení. Práce úkonů s koeficientem se sečte a vynásobí 0,7 (jen když jsou aspoň dva,
  zaokrouhluje se nahoru na minuty), práce barevného melíru se přičte celá. Působení je jedno, nejdelší
  z nich. Příklad (krátké): barvení 20 + 30, melír blond 30 + 40 → práce 35, působení 40.
  Cena se nemění.
- `ItemsOrder.sort`: úkony převzatého termínu se seřadí jako v balíčku, když mu přesně odpovídají,
  jinak podle `pravidla.poradi_ukonu`. Používá ho převzetí termínů (`FutureMigration`).
- Balíčky navíc: Střih pánský (jen střih), Barvení s melírem a střihem, Melír se střihem
  (zkratky BMS a MS ze starého kalendáře se na ně převádějí).
- Přehled si pamatuje odscrollování (`HomeState` drží hlavní obrazovka). Výběr termínu má pevné sloupce
  podle části dne (dopoledne / odpoledne / večer).
- Detail termínu má dole tlačítka v pevném pořadí Chemie, SMS, Upravit, Zrušit termín, Zavřít
  (`AppointmentActions`). Okno je širší než výchozí, aby se vešla do jedné řady; při velkém písmu se zalomí.
- Ikony štětce a hodin jsou vlastní `res/drawable/ic_brush.xml` a `ic_clock.xml`, základní sada ikon je nemá.
- Ikona aplikace (`ic_launcher_foreground.xml`) je logo Sedmikrásky překreslené podle fotky do křivek.

## Výběr úkonů tlačítky a nízká náročnost (ceník v6)

- Nový termín se skládá tlačítky (`core/.../Combos.kt`, testy `ComboTest.kt`): Barvení, Melír, Stříhání,
  Foukaná, Trvalá a Komplet (výchozí zapnutý). Každé tlačítko přidá své úkony, každý úkon jen jednou,
  pořadí podle `pravidla.poradi_ukonu`:
  - Barvení: dobarvení odrostů (přepnout na barvení / přeliv), mytí, foukaná
  - Melír: s barvením melír barevný (6 alobalů), jinak melír blond (přepnout na dobarvení melíru);
    mytí, regenerace / maska / styling, foukaná
  - Stříhání: střih · Foukaná: foukaná, RMS · Trvalá: mytí, trvalá, RMS · Komplet: mytí, foukaná, RMS
  Další úkony jdou přidat ručně. Upravovaný termín má rozsvícená tlačítka podle svých úkonů.
- Regenerace, maska a styling jsou jeden úkon `regenerace_maska_styling`. Starší ID převádí `Catalog.normalize`
  (pole `drive` v ceníku), víc starých úkonů se sloučí do jednoho.
- Nízká náročnost (`Appointment.lowDemand`, DB verze 6, `MIGRATION_5_6`): práce podle
  `prace_min_nizka_narocnost`, kde chybí, platí běžný čas. Cena se nemění. V souboru kartotéky
  `"nizka_narocnost": true`.
- Balíčky v ceníku zůstávají jen pro pojmenování termínu a převod starých zkratek.
