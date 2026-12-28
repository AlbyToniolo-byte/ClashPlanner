<div align="center">

<img src="docs/logo.svg" width="120" alt="Icona di Clash Planner">

# Clash Planner

Importa l'esportazione del villaggio di Clash of Clans, mostra i timer, avvisa quando finiscono e pianifica i lavori successivi.

[![Ultima release](https://img.shields.io/github/v/release/AlbyToniolo-byte/ClashPlanner?style=flat-square&color=1E86E5)](https://github.com/AlbyToniolo-byte/ClashPlanner/releases/latest) [![Android 13+](https://img.shields.io/badge/Android-13%2B-1E86E5?style=flat-square)](#installazione) [![Kotlin con Jetpack Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-F0A014?style=flat-square)](#sviluppo)

[Funzioni](#funzioni) · [Installazione](#installazione) · [Primo avvio](#primo-avvio) · [Privacy](#privacy) · [Sviluppo](#sviluppo)

</div>

> [!NOTE]
> App personale e non ufficiale. Non è un bot: non tocca e non legge nulla dentro il gioco.

<div align="center">

| In corso | Piano | Battaglie | Villaggio |
|:---:|:---:|:---:|:---:|
| <img src="docs/schermate/in-corso.webp" width="200" alt="Scheda In corso: timer, costruttori liberi e lavori da avviare"> | <img src="docs/schermate/piano.webp" width="200" alt="Scheda Piano: date finali, risorse necessarie e coda dei prossimi lavori"> | <img src="docs/schermate/battaglie.webp" width="200" alt="Scheda Battaglie: guerra tra clan con attacchi e basi rimaste"> | <img src="docs/schermate/villaggio.webp" width="200" alt="Scheda Villaggio: completamento del municipio e riquadri per ZapQuake, eserciti e livelli"> |

<sub>Schermate con dati inventati.</sub>

</div>

## Funzioni

| Scheda | Cosa mostra |
|---|---|
| **In corso** | Il prossimo miglioramento a finire, i costruttori liberi, i lavori da avviare adesso e i timer di costruttori, laboratorio, casa degli animali, base del costruttore e aiutanti. |
| **Piano** | La coda dei prossimi lavori di costruttori, laboratorio e animali, con costo, durata e data in cui tutto sarà al massimo per il municipio attuale. Riassume le risorse necessarie per i lavori dei prossimi 7 e 30 giorni. La linea del tempo mostra chi lavora a cosa e quando. Mostra anche gli equipaggiamenti e sconsiglia la guerra se un eroe è in miglioramento. |
| **Battaglie** | Facoltativa, richiede una chiave API. Guerra e lega tra clan con stelle, distruzione, attacchi rimasti e basi da attaccare. Classificata con zona di promozione o retrocessione, grafico dei trofei della settimana con le soglie, posizioni guadagnate da ieri, previsione di fine settimana, statistiche e settimane precedenti. Con la chiave si aggiornano anche i livelli di eroi, animali, truppe, incantesimi ed equipaggiamenti. |
| **Villaggio** | Tutte le voci in una schermata, a riquadri. Livelli attuali e massimi. Progressi, con percentuale di completamento e diario dei livelli guadagnati. Link esercito: incolla un link «Copia esercito» e mostra eroi, animali, equipaggiamenti, truppe, incantesimi e castello. L'esercito si può salvare con un nome, ricopiare o aprire nel gioco. ZapQuake: quanti fulmini e terremoti servono per finire il castello del clan o una difesa dopo Freccia gigante, Zaino a razzo o Sfera infuocata, con i tuoi livelli. |

<div align="center">

| Linea del tempo | ZapQuake |
|:---:|:---:|
| <img src="docs/schermate/linea-del-tempo.webp" width="200" alt="Linea del tempo: una riga per costruttore, laboratorio e animali, con i giorni della lega evidenziati"> | <img src="docs/schermate/zapquake.webp" width="200" alt="ZapQuake: castello del clan, livelli di equipaggiamenti e Terremoto"> |

</div>

Su schermi larghi, come i pieghevoli aperti, la navigazione passa di lato e il contenuto si dispone su due colonne.

<div align="center">
<img src="docs/schermate/pieghevole.webp" width="600" alt="Scheda In corso su un pieghevole aperto, con due colonne">
</div>

### Editor basi

Si apre da **Villaggio**, a schermo intero. Disegna una base del villaggio principale, dal municipio 2 al 19, con i pezzi che quel municipio può avere.

- **Costruire**: scegli un pezzo nelle schede in basso (Difese, Trappole, Risorse, Edifici) e tocca la griglia. I muri si tirano con il dito. Nella vista 3D si uniscono come nel gioco, con l'aspetto del livello massimo per quel municipio. Sotto la griglia ci sono gli strumenti, a destra i comandi per i pezzi scelti: rotazione, mira di Volanò e Sputafuoco, specchio, copia, recinto di muri. Copia e incolla funziona anche tra basi diverse, con annulla e ripeti.
- **Leggere uno screenshot**: subito dopo lo screenshot tocca Condividi e scegli «Leggi la base», oppure prendi l'immagine dal menu: la base viene ricostruita sul telefono, senza inviare l'immagine. I pezzi incerti hanno il bordo arancione; edifici in costruzione o coperti da eroi e fumetti possono mancare, quindi rende meglio uno screenshot dalla Modalità modifica del villaggio.
- **Guardare**: dal pulsante delle viste, 3D o dall'alto, guide di simmetria, solo muri, solo trappole, vista di chi attacca, ricerca di un edificio, blocco della base. Come sfondo puoi scegliere uno degli scenari del gioco: la miniatura si scarica la prima volta che la apri.
- **Analizzare**: raggi delle difese, mappa del danno contro terra o aria, portata di truppe e incantesimi, percorso indicativo di una truppa.
- **Conservare**: più basi con salvataggio automatico, versioni da ripristinare, note e schizzi. «Invia la base» crea un testo che un altro utente dell'app può incollare.
- **Ricalcare**: metti uno screenshot sotto la griglia e allinealo con due dita, quando la lettura automatica non riesce.

La base non si può copiare nel gioco: il link contiene solo un codice, la disposizione sta sui server di Supercell e solo Clash of Clans può crearla. Il percorso considera una truppa sola e la strada in più che accetta per evitare un muro è una stima. La mappa del danno somma tutte le difese a portata e non conta eroi, castello del clan, Torre degli incantesimi e Torre degli spuntoni.

### Fuori dall'app

- **Avvisi** quando finisce un miglioramento e quando un aiutante è disponibile. Con la chiave API, anche quando restano attacchi da fare in guerra o in classificata prima della scadenza.
- **Cinque widget**: Riepilogo, Prossima scadenza, Lavori in corso, Prossime mosse e Battaglie. Sotto le 24 ore il conto alla rovescia scorre al secondo. Quando ne aggiungi uno si apre una finestra con l'anteprima dal vivo: scegli cosa mostrare, colori, trasparenza, dettagli e cosa apre il tocco. Per cambiarli tieni premuto il widget sulla Home e apri le sue impostazioni.
- **Riquadro rapido** «Importa villaggio»: importa senza aprire l'app.
- **Importazione automatica**, facoltativa: all'uscita dal gioco legge l'esportazione appena copiata. Legge solo ciò che è stato copiato durante il gioco.

<div align="center">
<img src="docs/schermate/widget.webp" width="520" alt="I cinque widget: riepilogo, battaglie, lavori in corso, prossime mosse e prossima scadenza">
<img src="docs/schermate/widget-impostazioni.webp" width="200" alt="Finestra di un widget: anteprima, cosa mostrare, aspetto e trasparenza">
</div>

### Come ragiona il piano

- **Costruttori**: prima edifici dell'esercito, poi eroi, depositi, difese, infine trappole e collettori.
- **Laboratorio e animali**: prima ciò che compare negli eserciti salvati, poi i potenziamenti più rapidi.
- **Stella**: mette un elemento davanti agli altri.
- **Regole modificabili**: numero massimo di eroi in miglioramento insieme (predefinito 2), eroi liberi nei giorni della lega tra clan (dal 2 all'11 del mese), ore attive, mesi con Pass Oro e relativo sconto.
- **Ore attive**, spente in partenza: i lavori partono solo nella fascia in cui giochi, ma possono finire a qualsiasi ora. Se inizio e fine coincidono la fascia è tutto il giorno.
- **Aiutanti**: le durate tengono conto di apprendista e assistente.

### Come conta ZapQuake

- L'API non pubblica i livelli delle difese avversarie: l'app propone il massimo del municipio scelto e lo correggi guardando la base.
- Scegli gli equipaggiamenti da usare insieme, per esempio Freccia gigante e Zaino a razzo oppure la Sfera infuocata: il loro danno si toglie dai punti vita e gli incantesimi coprono il resto. Sulla Difesa aerea la Freccia vale doppio.
- L'app imposta da sola la combinazione di fulmini e terremoti che occupa meno spazio. Puoi cambiarla a mano, e vedi subito se l'edificio cade, quanto danno avanza o quanti punti vita restano. Se cambi edificio, equipaggiamenti o livelli, la proposta si ricalcola.
- Sotto trovi le altre proporzioni possibili: toccane una per impostarla.
- Il castello del clan è immune al Fulmine: contano solo equipaggiamenti e terremoti. L'app elenca anche le altre combinazioni possibili con i tuoi livelli, fino a cinque terremoti. La Sfera infuocata punta la difesa più vicina, quindi il castello deve stare nell'area dell'esplosione.
- Il conto vale per un solo edificio. Ogni equipaggiamento deve colpirlo una volta. Non considera raggio e riparazioni dei costruttori. Mancano le difese artigianali, i cui punti vita dipendono dai moduli.

> [!IMPORTANT]
> Le date sono teoriche, perché il piano suppone risorse sempre sufficienti e nessuna pausa, salvo le ore attive. Sono esclusi municipio, mura, edifici non ancora costruiti e Base del costruttore. I giorni in cui lo sconto del Pass Oro sale sono stimati.

## Installazione

Serve Android 13 o successivo. Puoi scegliere tra due modi:

- Scarica `ClashPlanner.apk` dall'[ultima release](https://github.com/AlbyToniolo-byte/ClashPlanner/releases/latest).
- Aggiungi `https://github.com/AlbyToniolo-byte/ClashPlanner` a [Obtainium](https://github.com/ImranR98/Obtainium), che trova da solo gli aggiornamenti.

## Primo avvio

1. Nel gioco vai su **Impostazioni → Altre impostazioni → Esportazione dati** e tocca **Copia**.
2. Apri Clash Planner: l'importazione parte da sola. In alternativa usa il riquadro rapido «Importa villaggio».
3. Dopo ogni nuovo lavoro avviato nel gioco, esporta di nuovo.

<details>
<summary>Importazione automatica (facoltativa)</summary>

Nella scheda **In corso** attiva «Importa quando esco dal gioco» e concedi i due permessi richiesti: accesso ai dati di utilizzo (per capire quando esci dal gioco) e mostra sopra altre app (per leggere gli appunti, che Android consente solo a chi è in primo piano). Nel gioco basta poi toccare **Copia**.

</details>

<details>
<summary>Guerra, trofei e livelli automatici (facoltativi)</summary>

Nella scheda **Battaglie** serve una chiave API personale:

1. Accedi a https://developer.clashofclans.com e crea una nuova chiave dal tuo account.
2. Come indirizzo IP consentito inserisci `45.79.218.79` (quello del proxy RoyaleAPI).
3. Copia la chiave e incollala nell'app.

</details>

## Privacy

| Dato | Dove va |
|---|---|
| Villaggio importato | Resta sul telefono. |
| Chiave API, tag di giocatore e clan (solo se colleghi la chiave) | [Proxy RoyaleAPI](https://docs.royaleapi.com/proxy.html), che li inoltra all'API ufficiale di Supercell. |

- Senza chiave API l'app non si collega a Internet.
- La chiave si rimuove dall'app e si revoca dal portale di Supercell.
- L'app non tocca e non legge nulla dentro il gioco. L'importazione automatica guarda solo quale app è aperta e legge solo ciò che è stato copiato durante il gioco.

## Sviluppo

- Kotlin e Jetpack Compose (Material 3), `compileSdk` 36, `minSdk` 33.
- Servono JDK 21 e Android SDK 36. Su Windows i comandi vanno eseguiti in Git Bash.

| Comando | Cosa fa |
|---|---|
| `bash build.sh` | Esegue test, lint e APK. Senza la chiave di firma l'APK resta non firmato in `app/build/outputs/apk/release/`. |
| `node tools/gamedata.mjs` | Rigenera nomi, costi, durate, punti vita delle difese, danno di incantesimi ed equipaggiamenti, ingombro e raggio degli edifici. |
| `node tools/icons.mjs` | Riscarica le icone di gioco. Va eseguito dopo `gamedata.mjs`. |

Gli script Node richiedono `gh` (GitHub CLI) autenticato.

## Crediti e note legali

- Nomi, costi, durate e punti vita da [clashy.py](https://github.com/ClashKingInc/clashy.py) di ClashKing, licenza MIT.
- Danno del Terremoto dalla [Clash of Clans Wiki](https://clashofclans.fandom.com/wiki/Earthquake_Spell), verificato con esempi pubblicati.
- Danno degli equipaggiamenti da [ClashCalc](https://github.com/abhis-s/oreCalc), licenza MIT.
- Immagini di gioco di Supercell, copiate senza modifiche da [ClashKingAssets](https://github.com/ClashKingInc/ClashKingAssets).
- Dettagli e altre fonti in [THIRD_PARTY.md](THIRD_PARTY.md).

<sub>This material is unofficial and is not endorsed by Supercell. For more information see Supercell's Fan Content Policy: www.supercell.com/fan-content-policy.</sub>
