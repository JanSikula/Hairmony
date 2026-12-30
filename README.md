# Hairmony

Android aplikace pro kadeřnictví s jedním křeslem. Plánuje termíny tak, aby se využila doba působení barvy, posílá SMS
připomínky a vede kartotéku klientek s recepturami. Běží v telefonu kadeřnice, bez vlastního serveru a bez měsíčních poplatků
(platí se jen SMS podle tarifu).

**[Stáhnout nejnovější verzi](https://github.com/JanSikula/Hairmony/releases/latest)** ·
[Příručka](docs/PRIRUCKA.md) · [Seznam změn](CHANGELOG.md) · [Ochrana dat](docs/OCHRANA-DAT.md) · [Vývoj](docs/VYVOJ.md)

![Přehled po týdnech](docs/obrazky/prehled.png)

## Co umí

- **Termíny:** výběr úkonů tlačítky, hned spočítaná cena a délka, tři nejbližší volné termíny a mřížka na 6 měsíců dopředu.
- **Využití působení:** během působení barvy nabídne čas pro další klientku.
- **SMS:** připomínka den předem v 16:00, potvrzení objednání a vlastní texty.
- **Google Kalendář:** termíny se do něj zapisují a ostatní události v něm blokují čas.
- **Kartotéka:** historie návštěv, receptury a chemie, načtení z Google Kalendáře a kontaktů, smazání klienta se zachováním historie.
- **Hovory:** během hovoru najde klientku podle čísla a převezme úkony z minula.
- **Chemie na období:** kolik které barvy a oxidantu bude potřeba na týden až 3 měsíce.
- **Statistiky** po měsících a za rok: hodiny na klientech a druhy úkonů, export do tabulky.
- **Pracovní doba, svátky a ceník** se mění přímo v aplikaci.
- **Tržby (EET 2.0), zatím jen zkušebně:** zaplacení termínu, storno, přehledy, export pro účetní a účtenka. Ostrý provoz je
  vypnutý, tržby jdou na testovací server Finanční správy.
- **QR platba:** kód na přesnou částku pro bankovní aplikaci klienta, s žádostí o okamžitou platbu.
- **Tisk účtenek** a QR kódů na Bluetooth tiskárně s papírem 58 mm, nebo přes tisk telefonu a do PDF.
- **Záloha a synchronizace** dvou telefonů přes Google Disk, návrat ke staršímu stavu.

Podrobně je vše popsané v [příručce](docs/PRIRUCKA.md).

## Instalace do telefonu

Potřebujete Android 8.0 nebo novější. Aplikace není v Google Play.

1. Na telefonu otevřete [nejnovější verzi](https://github.com/JanSikula/Hairmony/releases/latest) a stáhněte `Hairmony-x.y.z.apk`.
2. Soubor otevřete a povolte instalaci z neznámých zdrojů.

### První spuštění

1. Na hlavní obrazovce povolte kalendář a SMS, každé má vlastní tlačítko. Povolení SMS Android u aplikací mimo Google Play
   blokuje jako „omezené nastavení“. Aplikace ukáže návod: *Nastavení aplikace → ⋮ → Povolit omezená nastavení →
   Oprávnění → SMS → Povolit*.
2. V **Nastavení → Kalendáře** vyberte Google kalendář, kam se mají termíny zapisovat.
3. V **Nastavení → SMS připomínky a texty** zkontrolujte texty a klepněte na **Povolit běh na pozadí**. Samsung jinak aplikaci
   uspí a připomínky by odešly pozdě. Kontrola: *Nastavení telefonu → Aplikace → Hairmony → Baterie → Neomezeno*.
4. V **Nastavení → Záloha a synchronizace** zapněte zálohu přes Google účet. Účet musí být povolený v Google Cloud
   (viz [docs/VYVOJ.md](docs/VYVOJ.md#záloha-a-synchronizace-mezi-telefony)).

### Aktualizace

Novou verzi nainstalujte přes starou, data zůstanou. Platí to i pro přechod z testovací verze podepsané stálým klíčem
(0.1.2 a novější). Starou verzi neodinstalovávejte, tím by se smazala data v telefonu.
Máte-li dva telefony, aktualizujte oba.

Aplikace [Obtainium](https://obtainium.imranr.dev/) umí vydání hlídat a aktualizace nabízet. Stačí do ní vložit adresu
tohoto repozitáře.

## Vývoj

Aplikaci vyvíjí AI (Claude Code) podle slovního zadání, ručně se neprogramuje. Podrobnosti jsou v [docs/VYVOJ.md](docs/VYVOJ.md).

- `core/` – čistá logika bez Androidu: ceník, výpočet ceny, hledání termínů, pravidla SMS, zprávy EET, slučování změn. Má testy.
- `app/` – Android aplikace (Kotlin, Jetpack Compose, Room, WorkManager).
- `.github/workflows/build.yml` – testy, sestavení APK a vydání v Releases.

Testy lokálně: `./gradlew :core:test :app:testDebugUnitTest`
