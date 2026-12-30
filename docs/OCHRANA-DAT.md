# Ochrana dat

Aplikace pracuje s osobními údaji klientek. Tady je, kde jsou a kdo se k nim dostane.

## Kde data jsou

| Místo | Co tam je | Kdo to vidí |
|---|---|---|
| Telefon, úložiště aplikace | termíny, kartotéka, chemie, ceník, tržby, nastavení | jen aplikace |
| Telefon, úložiště klíčů Androidu | certifikát pro evidenci tržeb s klíčem | nikdo, aplikace jím jen podepisuje; nezálohuje se ani nepřenáší |
| Finanční správa (EET), zatím jen testovací server | částka, čas a číslo tržby, EIČ, číslo provozovny a pokladny | Finanční správa |
| Google Kalendář | termíny (jméno a úkony) | kdo má přístup k vybranému kalendáři |
| Google Kontakty | nové klientky, pokud je uložení zapnuté | majitel Google účtu |
| Google Disk, skrytá složka aplikace | celá data aplikace a až 30 denních kopií, jen po zapnutí zálohy | jen aplikace po přihlášení k účtu |
| Záloha telefonu u Googlu | data aplikace, pokud ji má telefon zapnutou | majitel Google účtu |
| Soubor se zálohou | celá data, **nešifrovaná** | každý, kdo soubor má |

Klient smazaný z kartotéky se jen skryje: jméno, telefon, poznámky a provedené návštěvy v datech aplikace i v zálohách zůstávají.
Úplně je odstraní jen *Nastavení → Údržba a testování → Smazat kartotéku*, a to u všech klientů.

Aplikace nemá vlastní server, reklamy ani měření používání. Vývojáři žádná data nechodí.
Finanční správě nejde jméno klientky ani úkony. Export pro účetní obsahuje popis z účtenky, jména ne.
Heslo k certifikátu se neukládá nikam.
QR kód k platbě obsahuje číslo účtu, částku a zprávu s datem, ne jméno klientky. Vytváří se v telefonu a nikam se neposílá.
SMS odcházejí přes operátora z čísla telefonu.

## Oprávnění

| Oprávnění | K čemu |
|---|---|
| Kalendář | zápis termínů a obsazený čas |
| SMS | připomínky a potvrzení |
| Kontakty (jen zápis) | uložení nové klientky |
| Telefon a Seznamy hovorů | poznání klientky podle čísla; čísla ze seznamu hovorů se nikam neposílají |
| Internet | záloha a synchronizace přes Google Disk, odesílání tržeb |
| Oznámení | upozornění na neodeslané tržby |
| Zařízení v okolí | tisk na spárované Bluetooth tiskárně |
| Běh na pozadí | včasné odeslání připomínek |

Aplikace funguje i bez povolení hovorů, kontaktů a zařízení v okolí, jen bez příslušné funkce.

## Doporučení

- Mějte na telefonu zámek obrazovky a u Google účtu dvoufázové ověření.
- Soubor se zálohou neposílejte e-mailem a po použití ho smažte.
- Prodáváte-li telefon, nejdřív v aplikaci zvolte *Odpojit tento telefon* a pak telefon obnovte do továrního nastavení.
- Soubor `.p12` s certifikátem po načtení z telefonu smažte a uschovejte ho mimo něj.
- Do poznámek a do popisu na účtenku pište jen to, co ke službě potřebujete.

## Pro vývoj

Repozitář je veřejný. Klientská data, exporty z Googlu, zálohy, certifikáty pro EET ani podpisový klíč do něj nepatří, a to ani jako
příklady v testech, komentářích nebo dokumentaci. Používejte smyšlená jména a čísla.
