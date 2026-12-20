# Clash Planner
App Android personale: importa l'esportazione del villaggio di Clash of Clans, mostra i timer, avvisa quando finiscono e pianifica i lavori successivi.

- Nel gioco: Impostazioni → Altre impostazioni → Esportazione dati → Copia.
- Poi riquadro rapido «Importa villaggio», oppure apri l'app.
- Widget 4x2: costruttori liberi, prossime scadenze e mossa successiva.
- Importazione automatica facoltativa: all'uscita dal gioco legge l'esportazione appena copiata. Non tocca e non legge nulla dentro il gioco.
- Con la chiave API aggiorna da sola i livelli di eroi, animali, truppe, incantesimi ed equipaggiamenti.
- Villaggio → Link esercito: incolla un link «Copia esercito», lo salva con un nome e mostra eroi, animali, equipaggiamenti, truppe, incantesimi e castello.
- Compilazione: `bash build.sh` (Git Bash). Dati di gioco: `node tools/gamedata.mjs`. Icone: `node tools/icons.mjs`.

Il villaggio importato resta sul telefono. Guerra e trofei sono facoltativi: con una tua chiave API, l'app invia chiave e tag di giocatore e clan al [proxy RoyaleAPI](https://docs.royaleapi.com/proxy.html), che li inoltra all'API ufficiale. Senza chiave non si collega a Internet.
Nomi, costi e durate da [clashy.py](https://github.com/ClashKingInc/clashy.py) di ClashKing (MIT, vedi [THIRD_PARTY.md](THIRD_PARTY.md)).
Installazione e aggiornamenti: APK nelle [release](https://github.com/AlbyToniolo-byte/ClashPlanner/releases), anche tramite [Obtainium](https://github.com/ImranR98/Obtainium). Serve Android 13 o successivo.

This material is unofficial and is not endorsed by Supercell. For more information see Supercell's Fan Content Policy: www.supercell.com/fan-content-policy.

This material is unofficial and is not endorsed by Supercell. For more information see Supercell's Fan Content Policy: www.supercell.com/fan-content-policy.
