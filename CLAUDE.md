# Pokyny pro AI vývoj

- Projekt vyvíjí výhradně AI, majitel (Honza) neprogramuje. Komunikace, komentáře v kódu,
  texty v aplikaci, commity a popisy PR jsou česky.
- Každou změnu dělej ve větvi a doruč jako pull request. Do `main` necommituj přímo.
- Logika bez Androidu patří do `core/` a musí mít testy (`./gradlew :core:test`).
  Hlavně hledání termínů (`SlotFinder`) a výpočet ceny (`PriceCalculator`).
- Výchozí ceník a pracovní doba jsou v `app/src/main/assets/sluzby.json`; testy čtou stejný soubor. V aplikaci je jde upravit
  v Nastavení (`CatalogStore`), takže aktuální hodnoty v telefonu se od souboru mohou lišit.
- Při každé změně chování aktualizuj `docs/PRIRUCKA.md` (pro uživatelku) a `docs/VYVOJ.md`, při větší i `README.md`.
- Změna, která má jít do telefonu, zvedá `hairmony.version` v `gradle.properties` a přidává oddíl do `CHANGELOG.md`.
  Sloučení do `main` pak verzi samo vydá (viz „Verze a vydání“ v `docs/VYVOJ.md`).
- Telefon: Samsung Galaxy A54, Android 17. Aplikace se instaluje jako APK z Releases, ne z Google Play.
- Nikdy necommituj podpisový klíč ani hesla, patří jen do GitHub Secrets.
- Repozitář je veřejný. Skutečná jména, čísla ani záznamy klientek do něj nepatří, ani jako příklady v komentářích a testech.
