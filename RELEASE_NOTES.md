# Note di Rilascio — AW Anime

Questo file contiene le note mostrate agli utenti nel popup aggiornamenti in-app e sul sito web.
Regole di stile: italiano semplice e chiaro per tutti, nessuna parola tecnica, nessun simbolo Markdown (`**`, `` ` ``, link), massimo 1-2 righe per punto, diviso in `✨ Novità` e `🛠️ Correzioni`.

## v1.9.8

🛠️ Correzioni
• Risolto il blocco dei comandi dal telefono (pausa, play, -10s, +10s e barra del tempo) durante la trasmissione su Smart TV DLNA come Telefunken, Toshiba, Hitachi, Finlux e JVC: i comandi ora vengono inviati uno alla volta senza congestionare la TV, con fallback automatico del formato di salto.
• Corretta la durata errata (come 388:03:20) mostrata su alcune Smart TV durante il casting, ripristinando il minutaggio reale, lo scorrimento sulla barra e il salvataggio dei progressi.
• Migliorato lo streaming locale verso Smart TV con controllo corretto di durata e dimensione del video e avviso chiaro sul telecomando se una TV blocca un comando via DLNA.

## v1.9.7

✨ Novità
• Countdown live di uscita per il prossimo episodio e per le nuove stagioni o film sequel annunciati (fonte AniList, senza account), visibili sia nella scheda dell'anime che direttamente nella Libreria.

🛠️ Correzioni
• Risolto il problema delle stagioni completate al massimo degli episodi (come 12/12) che restavano bloccate in "In visione" anziché passare subito in "Completati". Quando uscirà la nuova stagione, verrà spostata automaticamente nei tuoi Da vedere.

## v1.9.6

✨ Novità
• Aggiunti i pulsanti Salta Sigla e +85s con anteprima del minutaggio direttamente nel telecomando TV durante la trasmissione.

🛠️ Correzioni
• Risolto il blocco degli avanzamenti e dei salti sulla barra del tempo durante AirPlay su Apple TV: ora anche più salti rapidi di fila rispondono subito e restano perfettamente sincronizzati con la TV.
• Sincronizzazione automatica in tempo reale con Apple TV (anche quando usi il telecomando fisico della TV) e uscita pulita senza segnare l'episodio come terminato se interrompi la visione dalla TV.
• Risolti i rallentamenti durante più salti rapidi sulla barra del tempo sia sul telefono che sulla TV e migliorata la stabilità della connessione su Chromecast.

## v1.9.5

🛠️ Correzioni
• Risolto definitivamente l'errore HTTP 400 all'avvio del video su Apple TV: corretto un difetto nella codifica binaria dei comandi inviati alla TV che impediva la lettura della richiesta di riproduzione.
• Migliorata la compatibilità dei flussi video trasmessi su Apple TV conservando correttamente il formato dei segmenti durante la riproduzione in rete locale.

## v1.9.4

🛠️ Correzioni
• Risolto l'errore HTTP 400 all'avvio video su Apple TV (tvOS 26+): aggiornato il formato del comando di riproduzione, aggiunto il server di sincronizzazione oraria per Apple TV, corretto il formato dei flussi video HLS locali e la gestione degli identificativi di sessione.

## v1.9.3

🛠️ Correzioni
• Aggiunto supporto completo al nuovo protocollo video AirPlay di tvOS 18 e tvOS 26+: risolve il timeout dopo l'abbinamento del codice su Apple TV avviando subito il video tramite coda AirPlay moderna, sincronizzazione PTP e gestione automatica delle richieste playlist da Apple TV.

## v1.9.2

🛠️ Correzioni
• Risolto l'errore HTTP 470 su Apple TV con codice AirPlay attivo: ora AW Anime apre subito la finestra per inserire il codice a 4 cifre mostrato sulla TV, completa l'abbinamento completo e salva le chiavi in locale così le volte successive si collega in automatico senza richiedere più il codice.

## v1.9.1

🛠️ Correzioni
• Risolto il casting AirPlay sulle Apple TV moderne: aggiunto supporto completo ad AirPlay 2 con abbinamento sicuro, avvio immediato del video e richiesta del codice a 4 cifre se la tua Apple TV richiede un PIN.
• Fallback automatico intelligente per lo streaming verso Apple TV, così il video parte anche quando il server video richiede controlli aggiuntivi.
• Gli eventuali errori di connessione alla TV sono ora sempre visibili sullo schermo del player con pulsanti rapidi per riprovare o passare a Browser Smart TV.

## v1.9.0

✨ Novità
• Nuova funzione Trasmetti su TV integrata direttamente nel player: invia episodi e film su Android TV e Chromecast, Smart TV Samsung e LG (DLNA) e Apple TV (AirPlay) con streaming diretto a latenza minima.
• Modalità universale Browser Smart TV integrata per qualsiasi televisore, console o PC sulla stessa rete Wi-Fi, anche per episodi scaricati offline.
• Telecomando completo dal telefono con play/pausa, barra di avanzamento, cambio episodio diretto sulla TV, controllo volume e salvataggio automatico dei progressi.

🛠️ Correzioni
• Risolto il problema della ripresa episodi e film: uscendo e rientrando nello stesso episodio o film il video riparte ora esattamente dal secondo in cui ti eri fermato.

## v1.8.1

🛠️ Correzioni
• Risolto il mancato caricamento di molti sfondi banner e copertine salvate: le immagini vecchie vengono ora reindirizzate in automatico al dominio attivo.
• La finestra di personalizzazione del profilo non si chiude più per sbaglio mentre scorri gli sfondi o compili i campi, e ora include un'anteprima immediata dello sfondo scelto.

## v1.8.0

✨ Novità
• Interfaccia completamente riordinata e più pulita in tutta l'app: Libreria e Profilo sono ora separati in due comode sezioni dedicate, così trovi subito i tuoi anime senza dover scorrere.
• Impostazioni riorganizzate in 4 categorie chiare, Ricerca con barra unica e menu filtri a comparsa, Calendario con selettore settimanale a colpo d'occhio e Download raggruppati per serie.
• Controlli più essenziali su Home, Scheda Anime e Player per dare più spazio a copertine, episodi e video.

🛠️ Correzioni
• Foto profilo dalla galleria finalmente visibile correttamente nell'app e inclusa nella tessera profilo condivisibile.
• Risolte numerose discrepanze nell'importazione da Suite TV: serie con episodi in stagione zero, stagioni divise in più parti, film anime classici e pulizia automatica dei doppioni SUB e ITA.
• Maggiore affidabilità per sincronizzazione cloud tra account diversi, download offline interrotti, salvataggio locale e sicurezza di rete.

## v1.7.0

✨ Novità
• Accesso con Google ripristinato e schermata di benvenuto iniziale: scegli subito tra Accedi con Google, Email e Password oppure un Profilo Locale con nome e avatar senza perdere i dati salvati.
• Nuova scheda Profilo al posto di Libreria (accessibile anche toccando l'avatar in Home): banner e avatar personalizzabili anche dalla galleria, nome, bio e personaggio preferito.
• Vetrina Top 3 Anime del Cuore, DNA Anime con generi preferiti e distribuzione dei voti, 10 medaglie sbloccabili e tessera profilo condivisibile come immagine.
• Backup completo sul cloud anche per il profilo e collegamento rapido per passare da profilo locale ad account cloud in un tocco.

🛠️ Correzioni
• Importazione Suite TV ancora più precisa: supporta serie mai iniziate, serie in pausa, voti dai nuovi archivi, dati profilo e nomi tradotti in italiano senza limiti di blocchi ridotti.
• Statistiche più accurate senza doppi conteggi tra versioni SUB e ITA dello stesso anime e gestione corretta degli episodi zero nelle serie concluse.
• Risolti problemi di riproduzione video al cambio sorgente, icona notifiche di download e aggiornamento corretto dei voti e dei sequel nel cloud.

## v1.6.0

✨ Novità
• Account & Cloud Sync opzionale e gratuito: accedi con Google (1 tocco) oppure Email e Password dalla nuova scheda in cima alle Impostazioni o dall'icona nuvola nella Libreria.
• Sincronizzazione multi-dispositivo privata: mantiene allineati automaticamente Tracker, episodi visti, voti, rewatch, note personali, preferiti, notifiche per anime e preferenze principali tra tutti i tuoi dispositivi senza mai perdere dati.
• Controllo totale sulla privacy: l'app resta 100% utilizzabile anche offline e senza account; in qualsiasi momento puoi fare logout o eliminare i dati dal cloud e l'account mantenendo intatti i dati locali sul telefono.

🛠️ Correzioni
• Gestione intelligente di rimozioni e modifiche simultanee tra più dispositivi (unione episodi visti senza perdite ed eliminazione sincronizzata di titoli rimossi o tolti dai preferiti).

## v1.5.0

✨ Novità
• Nuovo Tracker serie nativo nella Libreria: organizza tutti i tuoi anime in 5 liste (In visione, Da vedere, Completati, In pausa, Abbandonati) con filtro rapido Preferiti e migrazione automatica di cronologia e preferiti esistenti.
• Divisione intelligente in In visione: trovi subito in alto gli anime con nuovi episodi pronti e sotto quelli in pari in attesa della prossima uscita settimanale.
• Controlli rapidi sugli episodi: spunta o deseleziona a mano i singoli episodi nella scheda anime, segna visti fino a un episodio o l'intera stagione, oppure usa il nuovo tasto +1 ep. direttamente nella Libreria.
• Statistiche profilo, voti e note: nuovo riepilogo con tempo totale visto, episodi, serie completate e media voto; puoi assegnare un voto da 1 a 10, contare i rewatch, scrivere note personali e raggruppare le stagioni dello stesso anime.
• Invito rapido al voto a fine stagione nel player e sincronizzazione completa di voti, rewatch, watchlist e serie in pausa con l'archivio di Suite TV.

🛠️ Correzioni
• Le serie segnate come In pausa, Abbandonate o Da vedere restano escluse da Continua a guardare in Home, e le serie Abbandonate non inviano più notifiche di default.

## v1.4.6

✨ Novità
• Ricerca nella Libreria: nuova barra di ricerca nella scheda Libreria per trovare subito qualsiasi anime in Cronologia e Preferiti, anche usando sigle, generi o con piccoli errori di battitura.
• Badge "Nuovo" su "Continua a guardare": quando esce un nuovo episodio di un anime in corso che stai seguendo, la scheda sale subito in prima posizione in Home con il numero del nuovo episodio pronto da guardare.

🛠️ Correzioni
• Risolto il problema dei nuovi episodi settimanali (come Tougen Anki) che non ricomparivano in Home in "Continua a guardare" dopo l'uscita, sia in versione SUB che in italiano.
• L'app ora controlla automaticamente il calendario settimanale all'avvio e quando la riapri dallo sfondo, così i nuovi episodi compaiono senza dover aggiornare manualmente.

## v1.4.5

🛠️ Correzioni
• Anime in corso già in pari (come JoJo Steel Ball Run): riparati automaticamente anche i vecchi dati salvati, così spariscono subito da "Continua a guardare" all'avvio.
• Stagioni con episodio 0 (come High School DxD Hero): l'episodio 0 viene segnato automaticamente come visto quando completi la stagione e non fa più ricomparire l'anime in "Continua a guardare".
• Migliorata la ricerca e importazione per titoli con il simbolo × (es. High School D×D, Hunter × Hunter, Spy × Family).

## v1.4.4

✨ Novità
• Nuovo tasto rapido ✕ sulle card di "Continua a guardare" in Home per nascondere subito un anime finito o interrotto (rimane comunque salvato nella Cronologia).

🛠️ Correzioni
• Anime in corso già in pari (come JoJo Steel Ball Run all'ultimo episodio uscito) non restano più bloccati in "Continua a guardare" e ricompaiono da soli quando esce il prossimo episodio.
• Gli anime interrotti o abbandonati su Suite TV (come Azur Lane) non compaiono più in "Continua a guardare".
• Risolto il conflitto durante l'importazione di serie con titoli simili (come Yu-Gi-Oh! 1998 e Yu-Gi-Oh! Duel Monsters) e aggiunta protezione contro eventuali errori temporanei di rete durante l'analisi del catalogo.

## v1.4.3

🛠️ Correzioni
• Risolto il blocco di connessione (errore 403) che poteva comparire su Home, Calendario e copertine dopo aver importato un archivio Suite TV.
• Importazione da Suite TV molto più leggera e sicura: ridotte drasticamente le richieste di rete, con salvataggio progressivo e ripresa automatica se ripeti l'importazione.
• Risolto il problema degli anime lunghi già finiti (come Yu-Gi-Oh! Duel Monsters e Yu-Gi-Oh! Zexal) che restavano in "Continua a guardare" dopo l'importazione.
• Migliorato il caricamento delle copertine degli anime importati.

## v1.4.2

✨ Novità
• Importazione completa da Suite TV: ora puoi selezionare direttamente l'archivio .zip esportato da Suite TV per importare i tuoi anime ed episodi visti, saltando in automatico serie TV e film non anime.
• Esportazione nativa per Suite TV: ora l'app esporta direttamente in formato .zip compatibile con Suite TV, con barra di avanzamento durante la sincronizzazione.

🛠️ Correzioni
• Migliorato il riconoscimento degli anime divisi in più parti o stagioni durante l'importazione da Suite TV.
• Finestra aggiornamenti ancora più ordinata con sezioni chiare per Novità e Correzioni.

## v1.4.1

✨ Novità
• Segnalazioni più semplici: ora puoi inviare bug o idee direttamente dall'app, senza account GitHub.
• Suite TV migliorato: il tasto TV apre direttamente la scheda dell'anime nell'app.
• Importazione Suite TV: ora puoi importare i tuoi episodi visti da file JSON nelle Impostazioni.

🛠️ Correzioni
• Calendario "I miei": non mostra più gli episodi SUB se stai guardando un anime in italiano.
• Impostazioni: gli avvisi di conferma ora compaiono in basso e scompaiono automaticamente.
• Finestra aggiornamenti più ordinata e facile da leggere.

## v1.4.0

✨ Novità
• Calendario personalizzato: mostra subito solo gli anime che stai guardando o seguendo, con campanella dedicata su ogni titolo.
• Nuove stagioni automatiche: l'app riconosce quando esce una nuova stagione di un anime che hai già visto, la salva nei Preferiti e ti avvisa.
• Anime Random ("Sorprendimi"): nuovo tasto in Home e in Cerca per farti consigliare un anime a caso.
• Ricerca potenziata: trova gli anime mentre scrivi, riconosce le sigle più comuni (es. aot, jjk, csm) e permette di filtrare per genere, formato e voto.
• Segnalazione bug direttamente dalle Impostazioni.

🛠️ Correzioni
• Il tasto Suite TV nella Libreria ora apre direttamente l'app invece del browser.
