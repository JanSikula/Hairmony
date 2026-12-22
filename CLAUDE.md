# Pokyny pro AI vývoj

- Projekt vyvíjí výhradně AI, majitel (Honza) neprogramuje. Komunikace, komentáře v kódu,
  texty v aplikaci, commity a popisy PR jsou česky.
- Každou změnu dělej ve větvi a doruč jako pull request. Do `main` necommituj přímo.
- Logika bez Androidu patří do `core/` a musí mít testy (`./gradlew :core:test`).
  Hlavně hledání termínů (`SlotFinder`) a výpočet ceny (`PriceCalculator`).
- Výchozí ceník a pracovní doba jsou v `app/src/main/assets/sluzby.json`; testy čtou stejný soubor. V aplikaci je jde upravit
  v Nastavení (`CatalogStore`), takže aktuální hodnoty v telefonu se od souboru mohou lišit.
- Při každé změně chování aktualizuj `README.md` a `docs/VYVOJ.md`.
- Telefon: Samsung Galaxy A54, Android 17. Aplikace se instaluje jako APK z Releases, ne z Google Play.
- Nikdy necommituj podpisový klíč ani hesla, patří jen do GitHub Secrets.
