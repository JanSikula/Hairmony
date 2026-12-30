# Příručka k aplikaci Hairmony

Popis všech funkcí verze 1.5. Instalace a první nastavení jsou v [README](../README.md#instalace-do-telefonu).
Obrázky obsahují smyšlené klientky, barvy se řídí nastavením telefonu.

- [Přehled termínů](#přehled-termínů)
- [Nový termín a úprava](#nový-termín-a-úprava)
- [Klientka podle hovoru](#klientka-podle-hovoru)
- [Kartotéka klientek](#kartotéka-klientek)
- [Chemie](#chemie)
- [Pracovní doba](#pracovní-doba)
- [SMS](#sms)
- [Tržby (EET)](#tržby-eet)
- [QR platba](#qr-platba)
- [Tiskárna účtenek](#tiskárna-účtenek)
- [Statistiky](#statistiky)
- [Google Kalendář](#google-kalendář)
- [Nastavení a ceník](#nastavení-a-ceník)
- [Záloha, druhý telefon a obnova](#záloha-druhý-telefon-a-obnova)
- [Pravidla plánování](#pravidla-plánování)
- [Když něco nefunguje](#když-něco-nefunguje)

## Přehled termínů

Hlavní obrazovka. Nahoře jsou ikony: kalendář navíc, chemie (štětec), pracovní doba (hodiny), tržby (účtenka), klienti (osoba)
a nastavení (ozubené kolečko).

![Přehled po týdnech](obrazky/prehled.png)

- **Přehled po týdnech:** po otevření je vždy vidět aktuální týden od dnešního dne. Přetažením prstem doleva / doprava
  (nebo šipkami) se listuje po týdnech, tlačítko *Dnes* vrátí zpět. Po víc než 10 minutách mimo aplikaci se přehled
  vrátí na aktuální týden sám.
- **Přehled jako časová osa:** práce je plný blok, působení světlý blok (mezera). Klientka zapsaná do působení
  jiné klientky je odsazená vpravo se značkou ◐. Za jménem je menším písmem jen „barvení / melír / střih“
  (barvení = i dobarvení odrostů, melír = i dobarvení melíru a barevný melír).
  V Google Kalendáři je termín jednou událostí na celou dobu.
- **Státní svátky:** aplikace o nich automaticky označí „nepracuje se“ a nenabízí v nich termíny. České svátky si počítá
  sama a přidá k nim státní svátky z Google kalendáře *Svátky v Česku*, pokud je v telefonu. Svátek jde otevřít
  v pracovní době stejně jako jiný den. Už objednané termíny zůstanou, jak jsou.
- **Kalendář navíc:** v *Nastavení → Kalendáře* jde vybrat další Google kalendář, jehož události se ukážou vedle
  termínů. Ikona kalendáře na hlavní obrazovce je skryje (zešedne) a zase zobrazí. Aplikace do něj nikdy nezapisuje
  a neblokuje podle něj volné termíny.
- **Termíny z kalendáře na přehledu:** události ve vybraném kalendáři, které začínají zkratkou úkonů
  (`BS Nováková`), se ukážou na hlavní obrazovce šedě s popiskem „z kalendáře“. Jsou jen pro čtení
  a SMS připomínka se k nim neposílá. Hledání volného termínu je bere jako obsazený čas.

## Nový termín a úprava

1. Klepněte na **Nový termín**, vyberte délku vlasů a úkony.
2. Klepněte na **Najít termín** a zvolte jeden z nejbližších volných termínů, nebo políčko v mřížce.
3. Vyberte klientku a termín zapište.

![Chemie na období a výběr termínu](obrazky/chemie-a-hledani.png)

- **Nový termín** ve třech krocích: 1) délka vlasů a úkony (balíček nebo jednotlivé úkony v pořadí, hned je vidět
  cena a délka, např. *660 Kč · 1 h 30 min, z toho 30 min působení*), 2) čas v mřížce, 3) klientka z kartotéky,
  z kontaktů telefonu, nebo nová. Nová klientka se uloží do Google kontaktů (účet vybraného kalendáře).
  U nové klientky jde listovat posledními hovory a převzít číslo i jméno; známé jméno se do kontaktů znovu neukládá.
- **Výběr úkonů tlačítky:** Barvení, Melír, Stříhání, Foukaná, Trvalá a Komplet (výchozí). Úkony se
  složí samy, každý jednou. Dobarvení odrostů jde přepnout na barvení / přeliv, melír blond na
  dobarvení melíru, u barevného melíru (melír spolu s barvením) se nastaví počet alobalů (výchozí 6).
- **Mazání úkonů z tlačítek:** mytí, foukanou a regeneraci / masku / styling jde v seznamu smazat.
  Když tlačítko (barvení, melír…) vypnete a znovu zapnete, jeho smazané úkony se vrátí.
- **Regenerace / maska / styling** je jeden úkon.
- **Nízká náročnost:** zaškrtávátko u nového termínu, zkrátí čas úkonů podle ceníku, cena zůstane.
- **Barvení s melírem:** když jdou barvení a melír v termínu za sebou, práce se sečte a vynásobí 0,7
  (melír barevný bez koeficientu) a působení je jen jedno, to nejdelší. Koeficient je v `sluzby.json`.
- **Dobarvení odrostů** má 30 min působení, melír blond, dobarvení melíru i barevný melír 30 min (podle tabulky úkonů).
- **Hledání termínu:** mřížka po měsících (6 měsíců dopředu), v měsíci se posouvá nahoru a dolů,
  na další měsíc se přejde přetažením prstem doleva / doprava nebo šipkami. V každém dni jsou políčka podle části dne
  (Po/St/Pá dopoledne a odpoledne, Út/Čt odpoledne a večer). V políčku je nejbližší volný čas,
  klepnutím se ukážou všechny možnosti po 15 minutách. Nahoře jsou 3 nejbližší volné termíny
  a filtry (část dne, dny v týdnu, od data, od hodiny), vybrané jsou modré. Značka ◐ = termín se vejde do působení jiné klientky.
- **Od hodiny:** vedle data *Od* jde zvolit nejdřívější hodinu začátku. Platí pro každý den, ne jen pro první: *Od 14:00*
  nabídne každý den jen začátky ve 14:00 a později. Části dne a dny, které do té doby skončí, se z mřížky schovají.
  *Kdykoliv* volbu zruší, nový termín začíná vždy bez ní.
- **Termín do působení s překryvem:** termín, který začíná v působení jiné klientky (nejdřív v okamžiku,
  kdy působení začne), se smí svou prací překrývat s její prací celkem nejvýš o 20 % vlastní práce
  (`prekryv_v_pusobeni` v ceníku). Dřív než na začátek působení se překrývající termín zapsat nedá.
- **Úprava termínu:** klepnutím na termín → *Upravit*: změna úkonů a nový čas (nebo ponechat původní).
  Tlačítka úkonů, které termín má, jsou rozsvícená. Vypnou se klepnutím, stejně jako u nového termínu.
  Událost v kalendáři se nahradí, při změně času se připomínka pošle znovu.
- **Zrušení termínu:** klepnutím na termín → *Zrušit termín*. Smaže se i z Google Kalendáře.
  Zapsaná tržba zůstane, vrácené peníze se zapisují jako [storno](#tržby-eet).

## Klientka podle hovoru

- **Klientka podle hovoru:** když se *Nový termín* otevře během hovoru, aplikace podle čísla najde klientku
  v kartotéce, ukáže ji nahoře a rovnou ji k termínu vybere (*Jiná klientka* výběr zruší). *Převzít úkony* nastaví
  úkony, délku vlasů a náročnost z poslední návštěvy. Ukáže i to, že už má klientka objednaný další termín.
  Nabízí se ještě 10 minut po zavěšení, pak se klientka vybírá klepnutím. Číslo, které aplikace nezná
  (není v kartotéce ani u žádného termínu), se tu neukazuje. Převezme se až po výběru času na kartě *Nová klientka*.
  Funguje u příchozích i odchozích hovorů, ne u skrytých čísel a hovorů přes WhatsApp apod.
  Potřebuje povolení *Telefon* a *Seznamy hovorů* (nabídne se na obrazovce Nový termín a v Nastavení).

## Kartotéka klientek

- **Kartotéka klientek (zkušebně):** historie návštěv načtená z Google Kalendáře a receptury z poznámek
  v Google Kontaktech. Ikona osoby na hlavní obrazovce → seznam klientek s hledáním → karta klientky
  (návštěvy, co si nechala dělat, receptura ke dni, jak často chodí; počítá se samo z historie i z proběhlých termínů).
  Klepnutí na naplánovaný termín otevře stejné
  okno jako v přehledu (chemie, SMS, úprava, zrušení). Nahoře v seznamu je klientka podle posledního hovoru,
  přetažením doleva se listuje na starší hovory (každé číslo jednou, nejvýš 50), i na čísla, která v kartotéce nejsou.
  Pro takové číslo jde rovnou založit novou kartu (jméno z kontaktů se předvyplní). Načtení v *Nastavení → Historie klientek*.
  Místo dvou souborů z Googlu jde načíst i připravený soubor kartotéky (`.json`, formát `hairmony-kartoteka`)
  s už zkontrolovaným párováním klientek a návštěv.
- **Smazání klienta:** karta klienta → ikona koše vpravo nahoře. Aplikace napřed ukáže, co se stane:
  - Karta zmizí ze seznamu, z nabídky u nového termínu i z hledání podle hovoru.
  - Provedené návštěvy, chemie a poznámky zůstanou uložené pro pozdější statistiky, tržby se nemění.
  - Budoucí termíny se zruší i v kalendáři, takže nepřijde ani SMS připomínka. Zůstanou termíny už zaplacené a termíny
    někoho jiného na stejném čísle (třeba manželky), okno je vypíše.
  - Kontakt v Google kontaktech zůstane, smazat ho jde jen tam. Do kartotéky se z něj klient sám nevrátí.

  Smaže se i v druhém telefonu a nevrátí ho ani nové načtení historie ze souborů. **Vrácení zpět:** *Klienti* → úplně dole
  *Smazaní klienti* → karta → *Vrátit do kartotéky* (zrušené termíny se neobnoví). Klient se vrátí i sám, když mu zapíšete nový
  termín pod stejným jménem a číslem.
- **Převzetí naplánovaných termínů:** po načtení historie nabídne *Nastavení → Historie klientek* převzít
  budoucí termíny ze starého kalendáře. Stanou se z nich běžné termíny aplikace (začátek a úkony zůstanou,
  konec a cena podle ceníku, SMS připomínka) a aplikace je zapíše do svého kalendáře. Soubor kartotéky
  může u termínu určit náročnost a přesné úkony, jinak se úkony odvodí ze zkratky (polodlouhé vlasy).

## Chemie

- **Chemie u návštěv:** klepnutím na návštěvu v kartě klientky, nebo na termín (v přehledu i na kartě) → *Chemie*.
  Každý řádek je jedna chemie: barva (kód, povinné), množství v g (povinné), čas v minutách, druh
  (barva / melír / trvalá), oxidant (síla v % a gramy) a poznámka. Tlačítkem *Řádek* se přidá další.
  Jde převzít chemii z minulé návštěvy. Chemie se dá načíst i ze souboru kartotéky (`.json`).
- **Chemie na období:** ikona štětce na hlavní obrazovce. Pro objednané termíny (výchozí příští
  týden, přetažením doleva / doprava nebo šipkami jiný) ukáže naposledy použitou chemii každé klientky pro objednaný úkon
  (barvení → barva, melír, trvalá) a součty podle kódu barvy a oxidantu. Termíny bez zapsané chemie
  jsou zvýrazněné. Nahoře jde přepnout na 1, 2 nebo 3 měsíce od zobrazeného týdne, šipky pak posouvají o celé období.
  Po zápisu chemie u termínu se vrátí na stejné období a místo v seznamu.

## Pracovní doba

- **Výchozí pracovní doba v aplikaci:** *Nastavení → Výchozí pracovní doba*, úseky pro každý den v týdnu. Na objednané termíny
  mimo novou dobu aplikace upozorní. Doba nastavená pro konkrétní den má přednost.
- **Pracovní doba pro konkrétní dny:** ikona hodin na hlavní obrazovce → měsíční přehled, kde je
  otevřený den modrý, zavřený červený, den s jinou dobou než obvykle žlutý a uplynulé dny šedé. Změněné dny jsou
  pod měsícem vypsané i s obvyklou dobou. Klepnutím na den jde nastavit
  jiné úseky (i víc za den), zavřít den nebo otevřít víkend, a jedním tlačítkem vrátit obvyklou dobu.
  Hledání volného termínu se změnou hned řídí (den má v mřížce popisek „jiná doba“). Už objednané
  termíny zůstanou, jak jsou; na ty mimo novou dobu aplikace při úpravě dne upozorní.

## SMS

- **SMS:** připomínka den předem v 16:00 z čísla telefonu, potvrzení při objednání, ruční SMS u termínu.
  Výchozí připomínka telefon salonu neobsahuje, jde přidat značkou `{telefon}`.
  Pevné linky a klientky s vypnutými SMS se přeskočí. Texty jdou upravit v Nastavení.

## Tržby (EET)

**Zatím jen zkušebně.** Tržby jdou na testovací server Finanční správy, nikde se neevidují a účtenka neplatí.
Povinnost evidovat tržby se touto verzí splnit nedá. Přepínač na ostrý provoz je v aplikaci vypnutý.

![Tržby](obrazky/trzby.png)

- **Zaevidování tržby:** klepněte na termín → *Zaevidovat tržbu*. V části *Co se dělalo* opravte úkony podle skutečnosti, cena se spočítá
  znovu. Dokud se úkony nezmění, platí cena domluvená v termínu. Částku i popis na účtenku jde ještě přepsat.
  Pak dole podržte *Zaevidovat*, dokud se tlačítko celé nevybarví. Když ho pustíte dřív, nic se nezapíše.
  Podle skutečných úkonů se opraví i termín a událost v kalendáři (úkony, délka a cena), čas začátku zůstane.
  Úřadu odejde jen částka, čas a číslo tržby, nikdy jméno klientky ani úkony.
- **Tržba bez termínu:** ikona účtenky na přehledu → *Tržba bez termínu*, třeba za prodaný šampon.
  I tady se *Zaevidovat* drží, dokud se tlačítko nevybarví.
- **Storno:** klepněte na tržbu (nebo v termínu na *Účtenka a storno*) → *Storno*. Jde vrátit celou částku i její část. Původní
  tržba zůstane a přibude k ní záporná. Po stornu celé částky jde termín zaplatit znovu.
- **Přehled:** ikona účtenky ukáže tržby za den nebo měsíc a součet. *Export* uloží do telefonu soubor `.csv` pro
  účetní, otevře se v Excelu. Jména klientek v něm nejsou.
- **Účtenka:** v detailu tržby *Účtenka*. Otevře se tisk telefonu, kde jde vybrat tiskárna nebo *Uložit jako PDF*.
  Účtenka je připravená na papír široký 58 mm. S vybranou Bluetooth tiskárnou je tu tlačítko *Vytisknout účtenku*,
  viz [Tiskárna účtenek](#tiskárna-účtenek).
- **Bez internetu:** tržba se uloží a pošle sama, jakmile to jde. Podle zákona musí odejít do 48 hodin, telefon proto upozorní
  po 24 a 42 hodinách. Když ji úřad odmítne (třeba kvůli certifikátu), upozorní hned.
- **Tržby nejdou smazat.** Zůstanou i po zrušení termínu, smazání termínů a obnově starší zálohy.

### První nastavení

1. Z webu Finanční správy [stáhněte testovací certifikáty](https://eet.gov.cz/cs/pro-vyvojare/dokumenty-ke-stazeni)
   (soubor `CAEET_Playground_2026_v1.zip`) a v telefonu ho rozbalte. Je v něm několik souborů `.p12`
   a textový soubor s heslem. Jsou veřejné, jen na zkoušení.
2. V aplikaci otevřete **Nastavení → Tržby (EET) → Načíst certifikát .p12**, vyberte jeden ze souborů `.p12` a opište heslo.
3. Do **Čísla evidenční jednotky** napište pro zkoušení `11` a doplňte název, adresu a IČO na účtenku.
   Název a adresu jde klávesou Enter rozdělit na víc řádků, třeba jméno ze živnostenského listu a pod ním název salonu.
   IČO má 8 číslic.
4. Klepněte na **Vyzkoušet spojení** a povolte **oznámení**.

Certifikát zůstává jen v tomto telefonu. Do zálohy ani na Google Disk se neukládá, heslo si aplikace nepamatuje. V novém telefonu
ho načtěte znovu.

**Dva telefony:** tržby zapisuje a odesílá jen jeden, aby neodešly dvakrát. Je to ten, kde se certifikát načetl první. Druhý je jen
ukazuje. Přepíná se v *Nastavení → Tržby (EET) → Evidovat z tohoto telefonu*, předtím ale zkontrolujte, že v původním telefonu
nic nečeká na odeslání.

## QR platba

![QR platba](obrazky/qr-platba.png)

1. V **Nastavení → QR platba** zadejte číslo účtu i s kódem banky (třeba `123456789/0800`) nebo český IBAN. Překlep aplikace
   většinou pozná a číslo neuloží. Tlačítkem *QR platba* tam jde ukázat zkušební kód na 1 Kč, načtěte si ho svou bankovní aplikací.
2. Při placení klepněte na termín → *Zaevidovat tržbu*, zkontrolujte částku a klepněte na **QR platba**. Stejné tlačítko má i
   *Tržba bez termínu*.
3. Klient kód načte ve své bankovní aplikaci a platbu potvrdí. Částka, účet a zpráva s datem se mu vyplní samy.
4. Zavřete kód a klepněte na **Zaevidovat**.

- **Aplikace nepozná, jestli peníze přišly.** Ověřte si to ve své bance, třeba zapnutým upozorněním na příchozí platby.
- **Okamžitá platba** dorazí během několika sekund, když ji umí obě banky. Jinak se pošle běžný převod.
- **EET:** platba přes QR kód v salonu se eviduje stejně jako hotovost, nejpozději ve chvíli, kdy ji klient ve svém telefonu
  potvrdí. Nečeká se, až peníze dorazí na účet. Platba na dálku (klient ji pošle až z domova) se neeviduje.
- Kód jde ukázat i v telefonu, který tržby neeviduje.
- Číslo účtu je součástí zálohy a přenese se i do druhého telefonu. Jméno klientky v kódu není.

## Tiskárna účtenek

Účtenky jdou tisknout přímo na malé Bluetooth tiskárně s papírem 58 mm, která umí příkazy ESC/POS. Připravené je to pro
GOOJPRT PT-210. Začněte zkušebním lístkem. Na konci každého lístku jsou dva prázdné řádky navíc, aby šel dobře odtrhnout.

1. Nabijte tiskárnu, vložte papír a zapněte ji. Termopapír tiskne jen z jedné strany; když vyjede prázdný, otočte ho.
2. V aplikaci otevřete **Nastavení → Tiskárna účtenek** a povolte *Zařízení v okolí*.
3. Klepněte na **Spárovat tiskárnu** a v nastavení telefonu ji vyberte (bývá pod názvem *PT-210*). PIN bývá `0000` nebo `1234`.
4. Vraťte se do aplikace, vyberte tiskárnu v seznamu a klepněte na **Vytisknout zkoušku**.

Na lístku zkontrolujte, že sedí háčky a čárky, rámeček je vidět celý, nic nechybí a QR kód jde načíst fotoaparátem.

- **Účtenka:** v detailu tržby *Vytisknout účtenku*. Tlačítko *PDF a jiná tiskárna* otevře tisk telefonu jako dřív.
- **QR platba:** v okně s kódem *Vytisknout*. Je to jen lístek k zaplacení, ne účtenka.
- **Když tisk nejde,** aplikace napíše proč: tiskárna je vypnutá nebo daleko, je vypnuté Bluetooth, chybí povolení. Došlý papír
  pozná jen u tiskárny, která ho umí ohlásit.
- „Odesláno do tiskárny“ znamená, že tiskárna data převzala. Jestli je lístek celý, zkontrolujte na papíru. Tisknout jde znovu,
  tržba se tím podruhé nezapíše.
- Výběr platí jen pro tento telefon, na druhém telefonu ji spárujte a vyberte zvlášť.

## Statistiky

*Nastavení → Statistiky*. Nahoře se přepíná *Měsíc* a *Rok*, šipkami se přechází na jiné období.

- **Hodiny na klientech:** čas s klienty v salonu i s působením. Když je jeden klient v působení a zároveň se pracuje na
  druhém, počítá se ten čas jednou. *Práce bez působení* je součet samotné práce. U období s barvením nebo melírem ze starého
  kalendáře chybí, protože v něm působení zapsané není.
- **Návštěvy a různí klienti** za období. Smazaní klienti se počítají dál.
- **Druhy úkonů:** kolikrát se dělal střih, barvení, melír a další, pod nimi jednotlivé úkony z ceníku. Barevný melír je jeden
  úkon bez ohledu na počet alobalů. Starý kalendář znal jen hlavní úkony, mytí a foukaná po střihu nebo barvení v něm nejsou.
- **Rok** má dole i jednotlivé měsíce, klepnutím se měsíc otevře.
- **Co se počítá:** termíny z aplikace a návštěvy z kartotéky, které už začaly. Objednané termíny jsou jen v řádku
  *Ještě objednáno*. Když klient nepřišel, termín zrušte, jinak se počítá jako návštěva. Události zapsané jen v Google Kalendáři
  se nepočítají.
- **Export do tabulky:** tlačítko *Export* vpravo nahoře uloží zobrazený rok jako `.xlsx` pro Excel nebo Google Tabulky.
  Má tři listy: měsíce, úkony po měsících a srovnání všech let. Jména klientů v něm nejsou.

## Google Kalendář

- **Zápis do kalendáře:** termín se uloží v aplikaci a zároveň do vybraného Google Kalendáře.
  Ostatní události v tom kalendáři (lékař, dovolená, ručně zapsané termíny) se berou jako obsazený čas.
- **Kontrola kalendáře:** při otevření aplikace se budoucí termíny, které ve vybraném kalendáři chybí,
  dopíšou (po změně kalendáře se přesunou). Ručně: *Nastavení → Údržba a testování → Zapsat chybějící
  termíny do kalendáře*, při chybě se ukáže důvod.

## Nastavení a ceník

![Nastavení a ceník](obrazky/nastaveni.png)

- **Nastavení:** ozubené kolečko otevře nabídku částí (ceník, pracovní doba, kalendáře, SMS, tržby, QR platba, tiskárna, hovory, záloha, historie, údržba).
  U každé je vidět, jak je nastavená; co potřebuje pozornost, je červeně.
- **Ceník a časy úkonů v aplikaci:** *Nastavení → Ceník a časy úkonů*. U každého úkonu jde změnit název, cenu, čas práce
  (běžný i při nízké náročnosti) podle délky vlasů a působení, nebo vrátit původní hodnoty. Jde přidat i vlastní úkon, v novém
  termínu je pod *Přidat další úkon*; použitý se nemaže, jen se přestane nabízet. Změna ceny nebo času se hned
  promítne i do naplánovaných termínů: přepočítá se cena a konec, začátek zůstane. Když se termín po prodloužení překryje
  s jiným nebo zasáhne mimo pracovní dobu, aplikace ho vypíše, ať ho zkontrolujete. Proběhlé a zaplacené se nemění.
  Stejný přepočet spustí i tlačítko *Přepočítat naplánované termíny*.
- **Nový ceník od 1. 1. 2027 (verze 1.5.2):** po aktualizaci platí nové ceny u všech úkonů, i u těch dřív upravených (upravené časy
  zůstanou), a objednané termíny od tohoto dne se přecení samy. Obnova staršího stavu ze zálohy vrátí i tehdejší ceny
  termínů, po dalším spuštění aplikace se znovu srovnají.
- **Pro testování:** *Nastavení → Údržba a testování* umí smazat všechny termíny (i jejich události
  v kalendáři) a smazat kartotéku, tu i s dřív smazanými klienty.

## Záloha, druhý telefon a obnova

- **Záloha a synchronizace:** *Nastavení → Záloha a synchronizace → Zapnout přes Google účet*. Každá změna (termíny, kartotéka,
  chemie, ceník, pracovní doba, nastavení SMS, tržby) se do pár vteřin uloží do skryté složky aplikace na Google Disku, bez internetu hned po
  připojení. Druhý telefon se stejným Google účtem změny převezme: v otevřené aplikaci zhruba do minuty, na pozadí asi do
  15 minut. SMS připomínky posílá jen jeden telefon (jde přepnout) a do kalendáře se termín zapíše jen jednou.
  Zálohují se i vybrané kalendáře: nový telefon si je po povolení kalendáře vybere sám, pokud je má.
  Na obou telefonech vyberte stejný pracovní kalendář. Upraví-li se tentýž termín na obou telefonech naráz, platí pozdější změna.
- **Obnova:** jednou denně se uloží kopie stavu (drží se 30 posledních), *Obnovit starší stav* k ní data vrátí v obou telefonech.
  Tržby obnova nesmaže ani nevrátí zpět.
  Kromě toho jde celá data uložit do souboru a zase z něj obnovit.
- **Potvrzení přihlášení:** Google zhruba jednou za 7 dní chce přihlášení potvrdit znovu. Na přehledu se ukáže upozornění,
  stačí *Nastavení → Záloha a synchronizace → Potvrdit přihlášení*, a to na každém telefonu zvlášť.
  Do té doby se data ukládají jen v telefonu, nic se neztratí.
- **Nový telefon:** nainstalujte aplikaci, zapněte zálohu se stejným Google účtem a zvolte **Převzít z účtu**.
  Starý telefon pak v aplikaci odpojte (*Odpojit tento telefon*) a na novém zkontrolujte, že je u SMS
  *Posílat z tohoto telefonu*. Kdo eviduje tržby, načte v novém telefonu i certifikát a zvolí *Evidovat z tohoto telefonu*.

## Pravidla plánování

- Jedno křeslo: práce na dvou klientkách se nikdy nepřekrývá.
- Během působení (délku určuje ceník) může kadeřnice obsloužit **jednu** další klientku,
  v salonu jsou tedy nejvýš 2 klientky současně.
- Celý termín včetně působení musí skončit před obědem (12:00) nebo koncem pracovní doby.
- Výchozí ceník, časy, běžný týden a pravidla (překryv, koeficient barvení s melírem) jsou v souboru
  [`../app/src/main/assets/sluzby.json`](../app/src/main/assets/sluzby.json). Ceník, časy a běžný týden jde změnit v Nastavení.

## Když něco nefunguje

| Co se děje | Co udělat |
|---|---|
| SMS nejde povolit, volba je šedá | *Nastavení telefonu → Aplikace → Hairmony → ⋮ → Povolit omezená nastavení*, pak *Oprávnění → SMS → Povolit*. |
| Připomínky chodí pozdě nebo nechodí | *Nastavení → SMS připomínky a texty → Povolit běh na pozadí*. V telefonu zkontrolujte *Aplikace → Hairmony → Baterie → Neomezeno*. Se dvěma telefony ověřte, který připomínky posílá. |
| Klientce SMS nepřišla | Klepněte na termín, je tam napsaný důvod (pevná linka, vypnuté SMS, chyba odeslání). Ručně jde poslat tlačítkem *SMS*. |
| Termín chybí v Google Kalendáři | *Nastavení → Údržba a testování → Zapsat chybějící termíny do kalendáře*. Při chybě se ukáže důvod. |
| Druhý telefon neukazuje změny | Na obou telefonech *Nastavení → Záloha a synchronizace → Synchronizovat teď*. Když chce Google potvrdit přihlášení, potvrďte ho. |
| Data se omylem smazala nebo změnila | *Nastavení → Záloha a synchronizace → Obnovit starší stav*. |
| Tržba čeká na odeslání | Zkontrolujte internet a v detailu tržby klepněte na *Poslat znovu*. Testovací server mívá odstávku ve čtvrtek od 20:00 do pátku 6:00. |
| Tržba je odmítnutá | V detailu tržby je důvod. Zkontrolujte *Nastavení → Tržby (EET)* (certifikát, číslo provozovny) a klepněte na *Poslat znovu*. |
| Certifikát nejde načíst | Zkontrolujte heslo (záleží na velkých písmenech) a že jste vybrali soubor `.p12`, ne celý `.zip`. |
| Aktualizace nejde nainstalovat | **Aplikaci neodinstalovávejte**, dokud nemáte zapnutou zálohu nebo uložený soubor se zálohou. Odinstalace smaže data v telefonu. |
