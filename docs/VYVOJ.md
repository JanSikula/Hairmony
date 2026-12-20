# Vývoj Hairmony

## Jak probíhá změna

1. Honza popíše změnu slovně (v projektu Claude nebo v GitHub issue).
2. AI vytvoří větev a pull request. GitHub Actions spustí testy a sestaví APK.
3. Testovací APK je v **Releases** jako *Pre-release* `pr-<číslo>`, dá se nainstalovat a vyzkoušet.
4. Po schválení a sloučení (merge) do `main` vznikne ostrá verze `v0.1.<číslo>`.

## Struktura

| Místo | Co obsahuje |
|---|---|
| `app/src/main/assets/sluzby.json` | ceník, časy úkonů, doby působení, balíčky, pracovní doba, části dne |
| `core/src/main/kotlin/cz/hairmony/core/` | `CatalogParser` (načtení ceníku), `PriceCalculator` (cena a fáze), `SlotFinder` (volné termíny), `Sms.kt` (mobilní čísla, šablony, čas připomínky) |
| `core/src/test/` | testy, běží při každé změně |
| `app/src/main/java/cz/hairmony/data/` | databáze termínů (Room), nastavení, kalendář, záloha |
| `app/src/main/java/cz/hairmony/sms/` | odesílání SMS a plánování připomínek (WorkManager) |
| `app/src/main/java/cz/hairmony/ui/` | obrazovky: přehled, nový termín, výběr termínu, nastavení |

## Jak se počítá termín

Každý úkon = práce (kadeřnice obsazená) a případně působení (kadeřnice volná).
Balíček „Barvení komplet, krátké“ dá fáze `práce 20 · působení 30 · práce 25`.
Sousední fáze stejného druhu se slučují, nulové (maska, styling) se vynechají.
U melíru barevného se cena i čas násobí počtem alobalů, působení se počítá jednou.
U hodinových úkonů (společenský účes) se cena počítá ze zadaných minut.

`SlotFinder` zkouší začátky po 15 minutách a navíc přesně v okamžiku, kdy jiné klientce začíná
působení. Termín projde, když:

- celý leží v jednom úseku pracovní doby (nepřesahuje oběd ani konec dne),
- jeho práce se nepřekrývá s prací jiné klientky,
- v salonu nejsou současně víc než 2 klientky,
- nepřekrývá se s blokovanou událostí v kalendáři.

## SMS připomínky

- Kontrola běží každý den v 16:00 a pojistně zhruba každou hodinu (Samsung může běh odložit).
- Připomínka se posílá jen den před termínem (od 16:00 do půlnoci). Termín domluvený po 16:00
  na zítřek dostane připomínku hned. Na termín na dnešek se připomínka neposílá.
- Odeslaná připomínka se u termínu označí, takže nikdy neodejde dvakrát.
- Česká čísla začínající 6 nebo 7 jsou mobilní, ostatní (2–5, 8, 9) se přeskočí.
  Zahraniční čísla se považují za mobilní.

## Oprávnění

- Kalendář (`READ/WRITE_CALENDAR`) a SMS (`SEND_SMS`) se žádají zvlášť, každé má na přehledu
  vlastní kartu a tlačítko (`ui/Permissions.kt`, `rememberPermissionRequest`). Odmítnutí jednoho
  neblokuje druhé.
- Aplikace se instaluje mimo Google Play, proto Android (od verze 13) bere SMS jako „omezené nastavení“
  a systémový dotaz jen zablokuje. Když se Android už nezeptá (zamítnuto natrvalo nebo omezené
  nastavení), aplikace ukáže návod a otevře nastavení aplikace:
  ⋮ → Povolit omezená nastavení → Oprávnění → SMS → Povolit.
- Stav oprávnění se načte znovu po každém návratu do aplikace.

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

## Omezení MVP a další etapy

- Ceník a pracovní dobu zatím nejde měnit v aplikaci, mění se v `sluzby.json` (nová verze aplikace).
- Termín nejde přesunout, jen zrušit a zapsat znovu.
- Etapa 2: kartotéka s recepturami, převod poznámek z Kontaktů, výpočet ceny ze skutečných úkonů,
  QR platba, statistiky.
- Etapa 3: sklad s fotkou regálu.
