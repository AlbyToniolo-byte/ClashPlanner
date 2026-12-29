# Dati di terze parti

`app/src/main/assets/names.json`, `upgrades.json`, `leagues.json`, `api_names.json`, `zapquake.json` e `base.json` derivano da [clashy.py](https://github.com/ClashKingInc/clashy.py), distribuito con questa licenza:

```
MIT License

Copyright (c) 2025 ClashKingInc
Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

Il danno del Terremoto in `zapquake.json` non è in quei dati. Provenienza e verifiche del 23/12/2026:

- Percentuali per livello (14,5, 17, 21, 25 e 29% dei punti vita massimi, 29% anche dal livello 6 all'8): [Earthquake Spell](https://clashofclans.fandom.com/wiki/Earthquake_Spell), Clash of Clans Wiki, testi [CC BY-SA 3.0](https://www.fandom.com/licensing).
- Colpi ripetuti (un terzo, un quinto, un settimo): stessa pagina e note di versione di Supercell di settembre 2015, riportate in [Version History/2015](https://clashofclans.fandom.com/wiki/Version_History/2015), con l'esempio 25%, 25/3%, 25/5%, 25/7%.
- Esempi usati nei test: la Difesa aerea di livello 6 nella pagina [Lightning Spell](https://clashofclans.fandom.com/wiki/Lightning_Spell/Home_Village) e la [tabella ZapQuake di WebHat](https://www.webhat.in/clash-of-clan-wiki/clash-of-clans-zapquake-table/), che coincide in tutte le righe con zero e un terremoto. Con due terremoti la tabella conta un fulmine in più in 11 righe su 175, perché calcola il secondo sui punti vita rimasti: qui si segue la nota di Supercell.
- Dalla wiki viene anche il municipio della [Torre pirotecnica](https://clashofclans.fandom.com/wiki/Firecracker_Tower).

Anche il danno di Freccia gigante, Zaino a razzo e Sfera infuocata in `zapquake.json` è aggiunto a mano. Viene da [ClashCalc](https://github.com/abhis-s/oreCalc) (`js/data/equipmentDamageData.js`, commit `fbaf0b5`, 23/12/2026), Copyright (c) 2025 Abhishek S., licenza MIT con lo stesso testo riportato sopra. Per la Freccia dal livello 9 coincide con il [bilanciamento di Supercell](https://supercell.com/en/games/clashofclans/blog/news/state-of-gameplay-part-2/) di maggio 2026, da cui viene anche il danno doppio della Freccia sulla Difesa aerea. Per lo Zaino i livelli 1, 21, 24 e 27 coincidono con quelli della [wiki](https://clashofclans.fandom.com/wiki/Rocket_Backpack). Riscontri fatti sugli estratti di un motore di ricerca, non sulle pagine intere. Per gli altri livelli e per la Sfera infuocata la fonte è una sola.

Anche l'immunità del castello del clan al Fulmine è aggiunta a mano: viene da ClashCalc (`js/data/targets/buildings.json`), che lo segna immune al Fulmine e non al Terremoto, con gli stessi punti vita. Che Terremoto e Sfera infuocata lo danneggino lo dice anche la pagina Earthquake Spell della wiki, letta negli estratti di un motore di ricerca.

In `base.json` vengono da quanto mostra l'editor di [Goofy Goblins](https://goofygoblins.gg/builder) (27/12/2026) le quantità e l'ingombro dei vessilli degli eroi, assenti nella fonte, e i municipi da cui si hanno capanna di B.O.B e officina artigianale. Le altre quantità per municipio, ricavate da clashy.py, coincidono con quelle dello stesso editor. Bersagli preferiti e salto dei muri in `Path.kt` sono inseriti a mano.

Il carattere dei titoli, `app/src/main/res/font/lilita_one.ttf`, è [Lilita One](https://github.com/google/fonts/tree/main/ofl/lilitaone) di Juan Montoreano, licenza [SIL Open Font License 1.1](https://openfontlicense.org). Il testo completo è in `licenses/OFL-LilitaOne.txt`, il riferimento anche nei metadati del file.

Le icone in `app/src/main/res/drawable` (esclusi `ic_bg`, `ic_fg`, `ic_mono`, `ic_tile`, `ic_base_editor` e `widget_bg`) riprendono le [Material Icons e i Material Symbols](https://github.com/google/material-design-icons) di Google, licenza [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0).

Le immagini in `app/src/main/assets/icons` sono di Supercell, copiate senza modifiche da [ClashKingAssets](https://github.com/ClashKingInc/ClashKingAssets), che ringraziamo; lo stemma delle Leggende viene dall'API ufficiale, un equipaggiamento recente da [Clash Armies](https://github.com/NinjaInShade/clash-armies). Anche le miniature degli scenari, che l'editor scarica da ClashKingAssets solo quando servono, sono di Supercell. Sono usate secondo la [Fan Content Policy](https://supercell.com/en/fan-content-policy/) e non rientrano nella licenza del codice.

Le immagini in `app/src/main/assets/poses` servono solo a riconoscere una base da uno screenshot e non compaiono nell'app. Sono sempre di Supercell: da `1000097-3` a `1000097-10` sono le difese di stagione di ClashKingAssets, copiate senza modifiche; le altre sono ritagli di schermate del gioco, senza nomi di giocatori o clan.

This material is unofficial and is not endorsed by Supercell. For more information see Supercell's Fan Content Policy: www.supercell.com/fan-content-policy.

Il carattere dei nomi, `app/src/main/res/font/alegreya.ttf`, è [Alegreya](https://github.com/google/fonts/tree/main/ofl/alegreya) di Juan Pablo del Peral (Huerta Tipográfica), licenza [SIL Open Font License 1.1](https://openfontlicense.org). Il testo completo è in `licenses/OFL-Alegreya.txt`.
