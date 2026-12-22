# Ochrana dat

Aplikace pracuje s osobními údaji klientek. Tady je, kde jsou a kdo se k nim dostane.

## Kde data jsou

| Místo | Co tam je | Kdo to vidí |
|---|---|---|
| Telefon, úložiště aplikace | termíny, kartotéka, chemie, ceník, nastavení | jen aplikace |
| Google Kalendář | termíny (jméno a úkony) | kdo má přístup k vybranému kalendáři |
| Google Kontakty | nové klientky, pokud je uložení zapnuté | majitel Google účtu |
| Google Disk, skrytá složka aplikace | celá data aplikace a až 30 denních kopií, jen po zapnutí zálohy | jen aplikace po přihlášení k účtu |
| Záloha telefonu u Googlu | data aplikace, pokud ji má telefon zapnutou | majitel Google účtu |
| Soubor se zálohou | celá data, **nešifrovaná** | každý, kdo soubor má |

Aplikace nemá vlastní server, reklamy ani měření používání. Vývojáři žádná data nechodí.
SMS odcházejí přes operátora z čísla telefonu.

## Oprávnění

| Oprávnění | K čemu |
|---|---|
| Kalendář | zápis termínů a obsazený čas |
| SMS | připomínky a potvrzení |
| Kontakty (jen zápis) | uložení nové klientky |
| Telefon a Seznamy hovorů | poznání klientky podle čísla; čísla ze seznamu hovorů se nikam neposílají |
| Internet | záloha a synchronizace přes Google Disk |
| Běh na pozadí | včasné odeslání připomínek |

Aplikace funguje i bez povolení hovorů a kontaktů, jen bez příslušné funkce.

## Doporučení

- Mějte na telefonu zámek obrazovky a u Google účtu dvoufázové ověření.
- Soubor se zálohou neposílejte e-mailem a po použití ho smažte.
- Prodáváte-li telefon, nejdřív v aplikaci zvolte *Odpojit tento telefon* a pak telefon obnovte do továrního nastavení.
- Do poznámek pište jen to, co ke službě potřebujete.

## Pro vývoj

Repozitář je veřejný. Klientská data, exporty z Googlu, zálohy ani podpisový klíč do něj nepatří, a to ani jako
příklady v testech, komentářích nebo dokumentaci. Používejte smyšlená jména a čísla.
