# AW Anime (Android Native)

🌐 **Sito web ufficiale (Download APK 1-click & Guida installazione animata):** [https://carloj005.github.io/aw-android/](https://carloj005.github.io/aw-android/)

App Android nativa (Kotlin + Jetpack Compose + Material You 3 Expressive + Media3 ExoPlayer) basata sull'ecosistema `aw-cli`, aggiornata per il nuovo **AnimeUnity (`https://animeunity.cx`)**.

## Novità v1.9.8 — Fix Comandi DLNA (Pausa, -10s/+10s, Seek) & Durata su Smart TV Telefunken / Vestel
- **Fix Durata `388:03:20` (bug 1000x millisecondi) & Comandi Bloccati su TV Vestel/Telefunken (`DlnaCastEngine.kt`)**:
  - Sanitizzazione di `TrackDuration` e `RelTime` in `DlnaDiscovery.parseDlnaTimeMs` / `sanitizeDlnaDurationMs` / `sanitizeDlnaPositionMs` per impedire che durate gonfiate di 1000x (`388:03:20` / `00:00:1397000`) corrompano barra di avanzamento, salti timeline e cronologia.
  - Serializzazione completa di tutte le chiamate UPnP SOAP tramite `soapMutex` + sospensione temporanea del polling (`2s`) durante i comandi utente per evitare collisioni sui server HTTP embedded single-thread delle Smart TV.
  - Negoziazione automatica di `Seek` con cache per sessione (`REL_TIME` `HH:MM:SS` → `H:MM:SS` → `ABS_TIME` → `HH:MM:SS.000` → `X_DLNA_REL_BYTE`), retry `Pause`/`Play` con verifica `GetTransportInfo`, supporto stato `PAUSED`, lettura volume iniziale `GetVolume` e risoluzione relativa di `controlURL`/`URLBase`.
- **Server Media LAN & Metadati DIDL-Lite (`LocalCastMediaServer.kt`, `PlayerViewModel.kt`)**:
  - Inseriti `duration` e `size` nei metadati `<res>` DIDL-Lite (`object.item.videoItem`) e fallback automatico `GET Range: bytes=0-0` quando il CDN rifiuta `HEAD` o omette `Content-Length`, sbloccando Pausa e Seek sulle Smart TV rigorose.
- **Telecomando Cast Reattivo (`CastManager.kt`, `CastOverlays.kt`, `PlayerScreen.kt`)**:
  - Debounce `140ms` sul cursore volume TV, guardia anti-sfarfallio Play/Pause (`playPauseHoldUntilMs`), disattivazione gesture player locale durante il casting e feedback non bloccante se la TV rifiuta un comando DLNA.

## Novità v1.9.7 — Countdown AniList Prossimo Episodio / Nuove Stagioni & Fix `12/12` Completati
- **Fix stagioni concluse bloccate in `In visione` (`Models.kt`, `HistoryRepository.kt`, `AppViewModel.kt`)**:
  - `WatchHistoryEntry.isSeasonConcluded` chiude subito la stagione in `Completati` quando tutti gli episodi previsti (`totalEpisodes`, es. `12/12`) sono visti, anche se AnimeUnity mantiene momentaneamente `status = "In corso"`.
  - `syncKnownEpisodeAvailability` e `syncAvailabilityFromFeeds` ora aggiornano anche `status` e `totalEpisodes` freschi (ripulendo eventuali `trackerStatus = WATCHING` residui).
- **Countdown live AniList (`AniListScheduleClient.kt`, `DetailScreen.kt`, `HistoryScreen.kt`)**:
  - Integrazione pubblica GraphQL (`https://graphql.anilist.co`, zero API key) con cache persistente TTL su `JsonFileStore` (`anilist_schedule_cache.json`, lookup `anilistId` con fallback `idMal`) per mostrare il countdown del prossimo episodio (`nextAiringEpisode`) e la data/stagione/giorni mancanti di eventuali sequel `ANIME` annunciati (`NOT_YET_RELEASED` / `RELEASING`).

## Novità v1.9.6 — Fix Skip & Timeline su AirPlay/Cast + Smart Skip TV
- **Fix Seeking & Skip Rapidi AirPlay 2 (`AirPlayCastEngine.kt`, `CastManager.kt`, `LocalCastMediaServer.kt`)**:
  - Sostituito il comando errato `setCurrentTime` con il comando AirPlay 2 RCS `type="seek"` (`kind="request"`, `messageID`, `item.uuid`, `CMTime` timescale `1000`), con fallback `/scrub` dotato di `CSeq`/header completi.
  - Aggiunto `CastManager.seekBy()` atomico con debounce/coalescing (200ms) e finestra `seekHoldUntilMs` per accumulare skip rapidi (`-10s`/`+10s`/`+85s`) in un solo comando senza salti indietro né congestione del socket.
  - Sincronizzazione periodica `playbackInfo` ogni 4s (e dopo ogni seek/play/pausa) per allineare posizione, durata e stato anche con il telecomando fisico Apple TV; fix falsi `ENDED` quando l'utente esce da AirPlay con il telecomando; reconnect automatico su socket stantio al cambio episodio.
  - Cache `.m3u8` (TTL 60s) e `call.cancel()` immediato su segmenti abortiti durante seek rapidi in `LocalCastMediaServer`; fix timeout `readLoop` in `ChromecastCastEngine`.
- **Miglioramenti UX Timeline (`CastOverlays.kt`, `PlayerScreen.kt`)**:
  - Aggiunti pulsanti **Salta Intro / Outro** e **+85s** + badge anteprima minutaggio nel telecomando Cast; watchdog anti-blocco slider su gesture interrotte; accumulo skip rapidi e blocco gesture locali durante il casting.

## Novità v1.9.5 — Fix Root Cause `CFBinaryPList` HTTP 400 su Apple TV (`POST /command`)
- **Fix trailer `bplist00` (`BinaryPlistCodec.kt`)**:
  - Calcolo di `offsetIntSize` su `offsetTableOffset` anziché `offsets.maxOrNull()`, rispettando l'invariante di Apple `CFBinaryPList.c:789` (`(1ULL << (8 * offsetIntSize)) > offsetTableOffset`). In precedenza l'envelope `{"params": {"data": innerBytes}}` di `POST /command` (`insertPlayQueueItem` / FCUP) aveva solo 5 oggetti (`maxOffset=26`) ma `offsetTableOffset >= 256`, causando `FAIL_FALSE` e `HTTP 400` a corpo vuoto su tvOS.
- **Relay HLS compatibile con AppleCoreMedia (`LocalCastMediaServer.kt`)**:
  - Conservate le estensioni sicure dei segmenti (`.ts`, `.m4s`, `.mp4`, `.vtt`, `.aac`, `.key`, `.m3u8`) nei percorsi riscritti del relay LAN e fallback `Content-Type` `video/mp2t` / `text/vtt` quando il CDN risponde `application/octet-stream`.

## Novità v1.9.4 — Fix `insertPlayQueueItem` HTTP 400 su Apple TV (tvOS 26.6+)
- **Allineamento completo alle implementazioni tvOS 26/27 verificate su hardware (`AirPlayCastEngine.kt`, `BinaryPlistCodec.kt`, `LocalCastMediaServer.kt`)**:
  - Sostituito il payload `insertPlayQueueItem` ridondante (14 chiavi con `Start-Position` + `Start-Position-Seconds` in conflitto) con il dizionario pulito a 4 chiavi (`uuid`, `mediaType`, `Content-Location`, `Start-Position-Seconds`) più fallback automatici a 3 chiavi e `mediaType=streaming`.
  - Aggiunto risponditore UDP RTP-NTP da 32 byte per `SETUP` NTP (con fallback PTP), `GET /info` via `RTSP/1.0` prima di `RECORD`, `channelID=$clientMac-RCS-1` coerente col `deviceID`, supporto `uint64`/`uint32` senza segno per `X-Apple-StreamID` e instradamento HLS VixCloud via relay locale con estensione `.m3u8` esplicita (`/s/<token>/master.m3u8`, `/s/<token>/seg.m3u8`).

## Novità v1.9.3 — Protocollo Video AirPlay 2 Moderno per tvOS 18–26+ (`PTP` + `POST /command` + FCUP)
- **Fix Timeout Post-Pairing su Apple TV con tvOS 18 / tvOS 26.6+ (`AirPlayCastEngine.kt`, `LocalCastMediaServer.kt`)**:
  - Implementata la nuova pipeline video AirPlay 2 introdotta nelle versioni recenti di tvOS: sessione `SETUP` con timing `PTP`, connessione `EventChannel` cifrato, registrazione Remote Control Session (`type=130`, `controlType=1`), avvio riproduzione tramite `POST /command` (`insertPlayQueueItem`, `setProperty`, `setRate` in doppio `bplist00`), avvio `/feedback` solo dopo la coda comandi e lettura stato live da `EventChannel` (evitando il vecchio `GET /playback-info` deprecato su tvOS 26).
  - Aggiunto gestore FCUP (`unhandledURL` su `EventChannel`) per servire playlist/chiavi HLS quando Apple TV non può scaricarle direttamente, mantenendo fallback automatico al vecchio `POST /play` per tvOS 13–17 e TV di terze parti.

## Novità v1.9.2 — Pairing HAP Completo AirPlay 2 (Fix HTTP 470 con Codice 4 Cifre & Riconnessione Senza PIN)
- **Full HAP Pair-Setup (M1–M6) + `/pair-verify` (M1–M4) in Pure-Kotlin (`AirPlayHapCrypto.kt`, `AirPlayCredentialStore.kt`, `AirPlayCastEngine.kt`)**:
  - Implementati `X25519` (RFC 7748) e `Ed25519` (RFC 8032) pure-Kotlin (compatibili Android API 26–36) + fallback automatico quando Apple TV rifiuta il transient pairing (`Flags=0x10`) con **HTTP 470**: passa subito a pairing completo `X-Apple-HKP: 3` riusando il codice a 4 cifre già comparso sulla TV.
  - Le credenziali `Ed25519` abbinate vengono salvate privatamente sul dispositivo (`airplay_credentials.json`): tutte le trasmissioni successive usano `/pair-verify` silenzioso con 1 solo tap e zero codici PIN.

## Novità v1.9.1 — Supporto Completo AirPlay 2 (Apple TV tvOS 13–18+) & Diagnostica Cast
- **AirPlay 2 Completo in Pure-Kotlin (`AirPlayHapCrypto.kt`, `BinaryPlistCodec.kt`, `AirPlayCastEngine.kt`)**:
  - Implementato handshake completo **HAP Transient Pairing** (M1–M4, `SRP-6a` 3072-bit `SHA-512` con PIN `3939`, `HKDF-SHA512`, cifratura **ChaCha20-Poly1305** a frame 1024 byte, `RTSP/1.0 SETUP`, `EventChannel` cifrato, `/feedback`, `RECORD`, `POST /play` in `bplist00` e `POST /rate?value=1.000000`) compatibile con tutte le Apple TV moderne (tvOS 13–18+) e fallback persistente AirPlay 1.
  - **Prompt PIN / Password interattivo (`AirPlayPinDialog`)**: se Apple TV richiede un codice a 4 cifre sullo schermo o una password, AW Anime mantiene il codice visibile sulla TV e consente l'inserimento diretto dall'app.
  - **Auto-Relay intelligente VixCloud**: verifica se lo stream è accessibile direttamente da Apple TV senza `Referer` (latenza ~0ms) e in caso di restrizioni CDN attiva automaticamente il relay HLS/MP4 zero-transcode (`LocalCastMediaServer`).
  - **Banner errori Cast sempre visibile (`CastErrorBanner`)**: eliminati gli errori silenziosi alla chiusura del selettore TV, con azioni rapide *"Riprova / Cambia TV"* e *"Browser Smart TV"*.

## Novità v1.9.0 — Casting Multi-Protocollo su Smart TV & Fix Ripresa Episodi (Issues #11, #12)
- **Casting su Dispositivi Esterni a Latenza Minima (`data/cast/` + `CastOverlays.kt`, Issue #11)**:
  - **Android TV / Google TV / Chromecast (`ChromecastCastEngine`)**: protocollo nativo Google Cast v2 su TLS LAN (senza SDK esterni pesanti) con invio diretto dello stream HTTPS 1080p HLS (latenza relay ~0ms).
  - **Samsung Smart TV (Tizen), LG webOS, Sony, Philips, Kodi (`DlnaCastEngine`)**: discovery SSDP + controllo UPnP/DLNA AVTransport & RenderingControl con relay HTTP `Range` zero-transcode (`LocalCastMediaServer`).
  - **Apple TV & TV AirPlay (`AirPlayCastEngine`)**: discovery mDNS `_airplay._tcp.` + streaming diretto HTTPS 1080p HLS verso AVPlayer nativo (con guida chiara se AirPlay 2 richiede PIN) + **Browser Smart TV** universale (`/tv/<code>`) utilizzabile su qualsiasi TV/console/PC sulla stessa rete Wi-Fi, anche per download offline.
  - Telecomando TV dedicato nel player (play/pausa, seek, `-10s/+10s`, cambio episodio su TV, volume TV, sincronizzazione automatica cronologia e ripresa sul telefono alla disconnessione).
- **Fix Ripresa Episodi e Film (`PlayerViewModel`, `PlayerScreen`, `HistoryRepository`, Issue #12)**:
  - Identificativo univoco `PlayerLaunchRequest.launchId` + `PlayerViewModel.resetSession()` su chiusura del player (elimina il riuso dello stato stantio con `pendingSeekMs = 0L` al rientro sullo stesso episodio/film).
  - Seek ufficiale Media3 `setMediaItem(item, startPosMs)` + fallback `STATE_READY`, guardia `persistProgress` anti-azzeramento durante buffering/uscita rapida e lookup normalizzato su `HistoryRepository.getEpisodeProgress` / `resolveResumeTarget`.

## Novità v1.8.0 — Redesign UI Completo, Fix Discrepanze Suite TV & Audit Sicurezza/Bug
- **Interfaccia Riordinata e Pulita (Material You 3)**:
  - Scala tipografica completa (`ui/theme/Type.kt`), 4ª tab ripristinata come **Libreria** con top-bar compatta e `PrimaryTabRow` a 2 sezioni (`Libreria (N)` | `Profilo & Stats`) così gli anime sono subito visibili sopra la piega.
  - **Home**, **Scheda Anime**, **Calendario** (selettore settimanale a 7 tile), **Ricerca** (barra unica + `SearchFiltersBottomSheet` + griglia generi 2 colonne), **Download Offline** (raggruppati per serie con filtri), **Impostazioni** (4 gruppi categorizzati + `SuiteTvSettingsBottomSheet` + `AccountManageBottomSheet` + `SecurityInfoDialog`), **Onboarding** e **PlayerTopBar** snelliti eliminando card e badge ridondanti.
- **Motore Discrepanze Suite TV & Auto-Riparazione Libreria**:
  - `HistoryRepository.healLibraryDiscrepancies()` (eseguito all'avvio e dopo import Suite TV con registrazione tombstone cloud): unifica automaticamente i doppioni sintetici `SUB`+`ITA` dello stesso anime, corregge gli episodi extra da recap `.5` (es. `13/12`) e aggiorna le voci `PLAN_TO_WATCH` a 0 episodi quando arrivano episodi visti.
  - Importazione Suite TV potenziata: promozione automatica degli episodi sequenziali in `season == 0` (*Call of the Night*), spillover su stagioni multi-cour o parti senza ID ARM (*Komi*, *Baki-dou*, *JoJo Stone Ocean Part 3*), filtro anti-collisione TMDB TV-vs-Movie (`filterMovieArmMappings`), pre-filtro franchise per i film anime classici pre-2018 e mantenimento stato `COMPLETED` sulle stagioni precedenti concluse.
- **Audit Bug, Concorrenza, Cloud Sync & Sicurezza**:
  - Fix caricamento avatar custom da galleria (`File` diretto in Coil + file timestampato atomico + orientamento EXIF + inclusione in `ProfileCardShareHelper` e `backup_rules.xml`), isolamento completo di `LocalSyncMetadata` al cambio account/logout, guardie anti-corruzione schema/chunk in `CloudSyncManager`, propagazione LWW delle cancellazioni intenzionali su `UserProfile` e controllo login recente prima di eliminare dati/account.
  - Enforcement HTTPS sui redirect HTTP (`HttpClients`), blocco anti-SSRF 6to4 IPv6 (`DohDns`), DoH + fallback API 28 firme in `AppUpdater`, controllo HTTP 416/EOF in `DownloadRepository`, throttle notifiche download in `DownloadWorker` e fix race `JsonFileStore.flush()`.

## Novità v1.7.0 — Google Sign-In, Benvenuto Iniziale, Hub Profilo Personalizzabile & Bugfix Suite TV
- **Fix Google Sign-In Release & Schermata di Benvenuto (`OnboardingScreen`)**:
  - Iniezione build-time di `BuildConfig.GOOGLE_WEB_CLIENT_ID` da `app/google-services.json` + regola `res/raw/keep.xml` (`tools:keep`) per impedire a `isShrinkResources = true` di rimuovere `@string/default_web_client_id`, più pulsante **"Continua con Google"** dentro `EmailAuthDialog` e unwrap sicuro `Activity` per `CredentialManager`.
  - Schermata di benvenuto iniziale per nuovi utenti e aggiornamenti (Google 1-tap, Email/Password o Profilo Locale con nickname e avatar preset/galleria, preservando sempre cronologia e libreria esistenti).
- **Nuova Tab `Profilo` Unificata (`HistoryScreen` + `ProfileComponents` + `ProfileCardShareHelper`)**:
  - Sostituisce la 4ª tab con **Profilo** (più avatar cliccabile nell'header della `HomeScreen`) in un unico `LazyColumn` con banner + avatar custom (`512x512` JPEG locale o URL) + bio + personaggio preferito, vetrina **Top 3 Anime del Cuore** (manuale o auto-suggerita), **DNA Anime** (Top 5 generi + istogramma voti `1–10 ★`), **10 Badge/Medaglie**, card **Condividi Profilo (PNG `1080×1350`)** via `FileProvider`, upgrade 1-tap Locale→Cloud, e `stickyHeader` con ricerca/filtri della Libreria.
  - Sincronizzazione LWW di `UserProfile` (`CloudUserProfile`) su Firestore e backup JSON locale aggiornato a `schemaVersion = 4`.
- **Audit Bugfix & Import/Export Suite TV `v1.44.0`**:
  - Supporto completo archivi Suite TV `.zip` con `profile.json`, serie mai iniziate (`watched=[]`), distinzione `snoozedAt` (`ON_HOLD`) vs `isStopped` (`DROPPED`), `titleRatings`, rimozione cap restrittivo (`MAX_SUITETV_IMPORT_GROUPS = 2500`), e fallback su slug ARM `anime-planet` / normalizzazione macron (`ō`/`ū`/`ā`).
  - Deduplicazione `SUB`+`ITA` nelle statistiche (`deduplicateTrackerItemsByAnimeId`), fix `isCaughtUp` per stagioni con Episodio `0`, aggiornamento dinamico `Referer`/`Origin` in `PlayerScreen`, icona monocromatica `ic_notification`, `getEntryByKeyLoaded` in `DownloadRepository`, sync cloud dopo il voto a fine stagione e scoperta sequel.

## Novità v1.6.0 — Account & Cloud Sync Firebase Privato (Issue #10 — Fase 2)
- **Firebase Auth & Cloud Firestore (Piano Gratuito Spark, `eur3`)**:
  - Login facoltativo **Google Sign-In (Android Credential Manager 1-tap)** ed **Email/Password** (accesso, registrazione e recupero password) in cima a `SettingsScreen` (`AccountCloudSyncCard`) e accesso rapido dall'header della **Libreria** (`LibraryCloudSyncPill` + `LibraryCloudSyncQuickSheet`).
  - Persistenza 100% **local-first**: l'app continua a funzionare completamente offline e senza account; anche in caso di logout o eliminazione dati cloud / account, i dati locali sul dispositivo restano intatti.
- **Motore di Merge Lossless Multi-Dispositivo (`data/sync/CloudSyncModels.kt` & `CloudSyncManager.kt`)**:
  - Snapshot compatto (`CompactWatchedEpisodes`, strip della trama ridondante in cloud preservata in locale) con suddivisione automatica in chunk `<= 700 KB` (`users/{uid}` inline fino a ~600 anime → 1 lettura / 1 scrittura per sync; overflow automatico in `users/{uid}/chunks/chunk_N` per librerie enormi).
  - Unione episodi visti senza perdite, LWW su `trackerStatus` (`statusUpdatedAt`), `userRating` / `rewatchCount` / `personalNote` (`metaUpdatedAt`), preferiti e notifiche per anime, più tombstone di eliminazione (`sync_meta.json`) contro la resurrezione dei titoli rimossi.
  - Sincronizzazione automatica con debounce `2.5s` sulle modifiche al Tracker/Preferiti e alla chiusura del player (zero scritture durante la riproduzione video), pull in background al rientro in app (cooldown `90s`) e regole Firestore (`firestore.rules`) isolate per `request.auth.uid == userId` con validazione schema e dimensioni.
- **Build Open-Source & CI Sicura**:
  - `app/google-services.json` escluso da git (`.gitignore`) e iniettato solo nelle release ufficiali via GitHub Secret `GOOGLE_SERVICES_JSON_BASE64`; plugin `com.google.gms.google-services` applicato in modo condizionale così eventuali fork/PR senza segreti compilano e funzionano in modalità solo-locale.

## Novità v1.5.0 — Tracker Serie Nativo Completo (Issue #10 — Fase 1)
- **Nuovo Hub Tracker nella tab Libreria (`HistoryScreen`)**:
  - 5 liste di stato (`In visione`, `Da vedere`, `Completati`, `In pausa`, `Abbandonati`) + vista `Tutti`, filtro rapido `Preferiti ❤️`, ordinamento (`Recenti`, `Titolo A-Z`, `Il mio voto ★`, `Progresso`), ricerca estesa anche alle note personali e toggle **`Raggruppa stagioni`** per raccogliere i franchise multi-stagione in card espandibili.
  - Migrazione automatica trasparente dei dati `v1.4.6` (preferiti mai iniziati → `Da vedere`, stagioni concluse finite → `Completati`, anime ongoing in pari → `In visione` sotto la sezione *In pari — in attesa uscita*, titoli nascosti/interrotti → `In pausa`).
  - **Banner Statistiche Profilo** (tempo totale visto in giorni/ore, episodi totali, serie completate, media voto) e tasto rapido **`+1 ep.`** sulle card + `TrackerEditBottomSheet` per modificare al volo stato, **voto personale `1–10 ★`**, **rewatch** e **nota personale**.
- **Controlli Manuali in Scheda Anime & Player**:
  - Card Tracker dedicata in `DetailScreen`, spunta `✓` indipendente su ogni singolo episodio senza avviare il video, azioni rapide *"Segna visti fino a Ep. X"*, *"Segna tutta la stagione vista"* e *"Azzera episodi visti"*.
  - `SeasonCompletedRatingCard` a fine stagione nel Player per assegnare al volo il voto `1–10 ★`.
- **Sync-Ready (`v1.6.0`), Backup `v3` & Suite TV `.zip`**:
  - Timestamp granulari (`statusUpdatedAt`, `metaUpdatedAt`) e merge LWW in `HistoryRepository`, backup JSON `schemaVersion = 3` retrocompatibile con `v2`, e import/export `.zip` Suite TV aggiornato con `rating`, `rewatchCount`, `isWatchlisted` e `isStopped`; serie `DROPPED` escluse di default da notifiche e calendario.

## Novità v1.4.6 — Fix Nuovi Episodi in "Continua a guardare" & Ricerca nella Libreria (Issues #8, #9)
- **Fix nuovi episodi settimanali in Home "Continua a guardare" (Issue #8)**:
  - `AppViewModel.loadHome` attende ora `historyRepo.awaitLoaded()` prima del sync, scarica in parallelo anche `/api/calendar` (scaldando subito la tab *Uscite*), sincronizza entrambe le varianti `SUB` e `ITA` esposte da `variants` (anche quando il calendario ha una sola voce `isDub=false`, come *Tougen Anki*), effettua un controllo leggero sugli ongoing non presenti nel feed e aggiorna silenziosamente su `ON_RESUME` dopo 15 minuti di inattività.
  - `HistoryRepository.syncKnownEpisodeAvailability` e `syncAvailabilityFromFeeds` impediscono a episodi più vecchi nello stesso feed di nascondere nuovamente l'anime, tracciano `newEpisodeDetectedAt` (senza alterare `updatedAt`) e promuovono subito i nuovi episodi in cima al carosello Home (esteso a 20 card) con badge dedicato `Nuovo • Ep. X`; sincronizzazione attiva anche dal worker notifiche in background.
- **Ricerca nella Libreria (Issue #9)**:
  - Nuova barra di ricerca Material 3 nella tab **Libreria** (`HistoryScreen`) con filtro live simultaneo su **Cronologia** e **Preferiti**, conteggi dinamici sulle tab, salto rapido all'altra sezione se i risultati sono lì e stato preservato tornando dalla scheda anime.
  - Motore `SearchUtils.filterLibraryItems` con supporto a normalizzazione Unicode (`×` → `x`), sigle (`aot`, `jjk`, `sbr`, `sololeveling`…), generi, tag lingua (`ita`/`sub`) e tolleranza ai refusi fuzzy.

## Novità v1.4.5 — Fix Auto-Riparazione Episodi Usciti, Episodio 0 & Simbolo `×`
- **Auto-riparazione episodi usciti (`Steel Ball Run` & anime in corso)**: `HistoryRepository.syncKnownEpisodeAvailability` e `mergeRichAnimeMetadata` correggono ora i contatori `releasedEpisodes` precedentemente sovrascritti da `totalEpisodes` (es. `11 → 10` su *Steel Ball Run*), nascondendo subito all'avvio gli anime in corso già in pari.
- **Supporto Episodio `0` (es. *High School DxD Hero* `0..12`)**: `syncKnownEpisodeAvailability` confronta `lastEpisodeNum` anziché `episodes.size` (evitando falsi "nuovo episodio" su serie con Ep. `0`/`.5`), segna automaticamente l'Episodio `0` come completato sulle stagioni finite sia in importazione Suite TV che aprendo la scheda anime.
- **Normalizzazione `×` (`U+00D7`)**: `SearchUtils.normalizeSearchText` e `SuiteTvIntegration.cleanTitleForSuiteTv` convertono `×` in `x` per riconoscere senza errori *High School D×D*, *Hunter × Hunter* e *Spy × Family*.

## Novità v1.4.4 — Fix Definitivo "Continua a guardare" (Anime in Corso, Interrotti Suite TV, Yu-Gi-Oh! & Tasto ✕)
- **Tasto rapido `✕` su "Continua a guardare" in Home**: permette di nascondere con 1 tocco qualsiasi anime da "Continua a guardare" (via flag persistente `hiddenFromContinueWatching` su `WatchHistoryEntry`) mantenendo intatta la cronologia in *Libreria → Cronologia* (si ripristina automaticamente se riprendi a guardare un nuovo episodio).
- **Fix anime in corso già in pari (es. *JoJo Steel Ball Run* `Ep. 10/11`)**: `WatchHistoryEntry.isCaughtUp` e l'importatore Suite TV confrontano ora con `releasedEpisodes` (episodi realmente usciti) invece di `totalEpisodes` (episodi futuri pianificati), nascondendo subito i titoli in pari fino all'uscita del prossimo episodio.
- **Rispetto flag `isStopped` / `isHidden` di Suite TV**: gli anime interrotti/abbandonati su Suite TV (es. *Azur Lane*) restano in Cronologia ma non affollano più "Continua a guardare"; quelli nascosti vengono saltati.
- **Fix collisione serie omonime & resilienza ARM**: `canUseLocalOnly` verifica ora la corrispondenza esatta per `anilistId`/`malId` (impedendo a *Yu-Gi-Oh!* 1998 di sovrascrivere *Yu-Gi-Oh! Duel Monsters*), i metadati freschi di `/api/archive` hanno priorità sulla cache locale, `lookupArmByTvdbId`/`lookupArmByTmdbId` distinguono `HTTP 404` da errori temporanei `429`/`5xx` con retry automatico, e vengono preservati i film assegnati a stagioni numerate TVDB (es. *Initial D Third Stage* = S3).

## Novità v1.4.3 — Hotfix Anti-Rate-Limit Import Suite TV, Copertine & Serie Continue
- **Fix definitivo blocco WAF `HTTP 403` dopo import `.zip` Suite TV**:
  - Importazione ristrutturata in 2 fasi: **Fase 1** pre-filtra in parallelo su ARM v2 tutti i titoli non-anime (zero chiamate verso AnimeUnity); **Fase 2** interroga AnimeUnity in modo sequenziale e cadenzato (`1` sola richiesta leggera `/api/archive?query=...&page=1` per anime con pausa `450ms`, **zero** chiamate `getEpisodes()`, riuso immediato dei titoli già presenti in libreria, salvataggio incrementale ogni 15 anime e circuit-breaker su `RateLimitedException` HTTP `403`/`429`).
  - `AnimeUnityClient` ora gestisce `RateLimitedException` su `ensureSession`, `apiGetJson`, `inertiaGet` e `getEpisodes` con singolo refresh pulito dei cookie (`MemoryCookieJar.clear()`) senza spammare 24 TLD alternativi quando AnimeUnity limita temporaneamente l'IP.
  - Anche l'esportazione Suite TV è ora cadenzata (`350ms` sequenziale) nell'arricchimento dei metadati mancanti.
- **Fix copertine mancanti**: `HttpClients.imageClient` (Coil) invia lo stesso `User-Agent` mobile del client principale e `AnimeUnityParser` legge il fallback `image_variants.*` quando `images.*` è assente.
- **Fix serie continue multi-stagione in "Continua a guardare"** (es. *Yu-Gi-Oh! Duel Monsters* 224 ep., *Yu-Gi-Oh! Zexal* 146 ep.): esclusi film/OVA/speciali dal conteggio ARM e appiattimento automatico delle stagioni TVDB verso le serie uniche su AnimeUnity; `HistoryRepository.mergeImport` ripara automaticamente anche eventuali voci parziali già importate in precedenza (`47/224` → `224/224`).

## Novità v1.4.2 — Sincronizzazione Nativa Suite TV (.zip / .ndjson) con Filtro Automatico Non-Anime
- **Importazione Nativa `suite-export-*.zip`**: *Impostazioni → Integrazione Suite TV → Importa .zip* legge direttamente l'archivio ufficiale di Suite TV (`manifest.json`, `shows.ndjson`, `movies.ndjson`), oltre a `.ndjson` singoli e Trakt `.json`.
- **Matching Preciso Multi-Stagione & Filtro Non-Anime**: reverse-mapping via ARM v2 (`/api/v2/thetvdb`, `/api/v2/themoviedb`) che scarta istantaneamente serie/film live-action non-anime, abbina ogni stagione tramite ID AniList/MAL su AnimeUnity (gestendo anche anime split-cour come *JoJo* S2/S5 e serie continue come *Yu-Gi-Oh!*), conserva i timestamp `watchedAt` reali e mostra avanzamento live durante l'importazione.
- **Esportazione Nativa `suite-export-aw-anime.zip`**: *Esporta .zip* genera l'archivio nativo Suite TV v1 (`manifest.json`, `shows.ndjson`, `movies.ndjson`) con `tvdbId` risolto e stagioni unificate per serie.
- **Note rilascio semplificate (`RELEASE_NOTES.md`)**: separazione tra changelog tecnico (`README.md`) e note brevi in italiano semplice per il popup aggiornamenti in-app.

## Novità v1.4.1 — Segnalazioni Bug Anonime, Suite TV Diretto + Import JSON, Fix Calendario Lingua & Snackbar
- **Segnalazione Bug & Idee Anonima (Zero Account GitHub)**: il modulo in *Impostazioni → Segnalazione Bug & Feedback* invia ora direttamente la segnalazione tramite relay serverless Cloudflare Worker (`aw-anime-reports`) che apre in automatico la issue sul repository senza richiedere account GitHub (con opzioni rapide Condividi, Copia e GitHub).
- **Suite TV — Apertura Diretta Pagina Anime + Importazione JSON (Issue #5)**:
  - Il tasto TV in Libreria, Scheda e Player ora risolve automaticamente l'ID **TheTVDB** dell'anime (via ARM / ani.zip) e apre direttamente la **pagina esatta dell'anime** dentro l'app nativa Suite TV (`https://www.suitetv.app/it/series/<tvdbId>`), senza copia-incolla! E nel raro fallback testuale pulisce correttamente anche i sottotitoli d'arco (es. `"Tougen Anki: Nikko Kegon Falls Arc"` → `"Tougen Anki"`).
  - Aggiunta l'**Importazione JSON da Suite TV** (*Impostazioni → Integrazione Suite TV → Importa JSON*) compatibile con export **Suite TV / TV Time JSON** e **Trakt v2 JSON**, con merge senza perdita sulla cronologia locale.
- **Fix Calendario "I miei" su lingua SUB/ITA**: se segui un anime solo in italiano (es. *JoJo Parte 7 ITA*), il calendario personalizzato non mostra più la versione duplicata in lingua originale (SUB), rispettando la lingua scelta per ogni franchise.
- **Fix messaggi in Impostazioni (Snackbar auto-dismiss)**: i messaggi di stato (es. segnalazione inviata, cache svuotata, backup/import) ora compaiono in basso come Snackbar temporanea che scompare automaticamente invece di restare fissa in alto.
- **Popup aggiornamenti con novità reali**: la finestra di aggiornamento ora formatta in modo pulito le funzionalità e i fix della release (eliminando i link grezzi `Full Changelog`), con estrazione automatica delle note da `README.md` in CI.

## Novità v1.4.0 — Calendario Personalizzato, Auto-Sequel, Random Anime, Ricerca Potenziata, Bug Report & Fix Suite TV
- **Calendario Personalizzato & Notifiche per Singolo Anime**: la tab **Uscite** ora si apre di default su **I miei** (mostrando solo gli anime che stai guardando, i Preferiti e le nuove stagioni rilevate dei tuoi franchise, con conteggio per giorno e tasto rapido *"Mostra tutto il palinsesto"*). Ogni anime nel Calendario, nella Scheda e nella Libreria ha ora la sua campanella **🔔 / 🔕** per decidere esattamente di quali anime ricevere le notifiche.
- **Rilevamento Automatico Prossima Stagione / Sequel**:
  - In ogni scheda anime viene mostrata la card **"Prossima stagione disponibile"** (e il carosello **"Stagioni & Correlati"**) grazie a `relatedAnimes`. Quando completi una stagione, la stagione successiva viene evidenziata e salvata automaticamente.
  - Se un franchise che hai già guardato/finito riceve in futuro una **nuova stagione** nel calendario o nelle ultime uscite (es. *Solo Leveling* S1 → S2 → futura S3), AW Anime la rileva, la salva automaticamente nei Preferiti, ne attiva le notifiche e ti avvisa con una notifica dedicata.
- **Anime Random ("Sorprendimi")**: nuovo pulsante 🎲 in Home e nella tab Cerca collegato al picker `/random` di AnimeUnity (salta automaticamente gli anime che hai già completato), con anteprima trama/voto/generi e tasti *"Un altro"* / *"Apri scheda"*.
- **Ricerca Potenziata**: ricerca live con debounce durante la digitazione, espansione automatica delle sigle più comuni (`aot`, `jjk`, `csm`, `mha`, `kny`, `hxh`, `fma`, `opm`, `sbr`, `sololeveling`…), esplorazione diretta per **Genere** e **Formato** (`TV`, `Film`, `OVA`, `ONA`) anche a barra vuota, e ordinamento personalizzabile (`Cronologico`, `Voto ★`, `Più recenti`, `Popolari`).
- **Segnalazione Bug & Idee In-App**: nuova sezione in *Impostazioni → Segnalazione Bug & Feedback* per inviare bug o proposte direttamente su GitHub con diagnostica dispositivo precompilata (versione app, API Android, dominio attivo) o copiare il report negli appunti.
- **Fix apertura app nativa Suite TV**: il tasto TV nella Libreria (e nelle schede/player) ora apre direttamente l'app nativa Android `com.nicolasbordeaux.suitetv` invece del browser, copiando il titolo pulito negli appunti per cercarlo subito.

## Novità v1.3.2 — Link Supportati AnimeUnity & Fix "Continua a guardare"
- **Apertura diretta link AnimeUnity (Issue #3)**: toccando un link `animeunity.*` ricevuto o dal browser (scheda `/anime/<id>-<slug>`, episodio diretto `/anime/<id>-<slug>/<videoId>`, `/calendario`, `/archivio?title=...`, `/top-anime`), AW Anime si apre direttamente sul contenuto corrispondente (con riconoscimento automatico SUB/ITA sugli episodi condivisi e tasto **"Attiva"** in *Impostazioni → Link supportati AnimeUnity* per Android 12+).
- **Fix "Continua a guardare" su stagioni finite (Issue #4)**: quando completi l'ultimo episodio di una stagione (o l'ultimo episodio uscito di un anime in corso), il titolo scompare automaticamente dal carosello *"Continua a guardare"* in Home restando comunque salvato in *Libreria → Cronologia* (e ricompare da solo se esce un nuovo episodio).

## Novità v1.3.1 — Hotfix R8 Full Mode (WorkManager / Room / Coil)
- **Fix crash all'avvio su Android (`v1.3.0`)**: R8 Full Mode di AGP 9 rimuoveva il costruttore riflessivo di `WorkDatabase_Impl` (Room/WorkManager), `WorkerParameters` e l'interfaccia `coil.ImageLoaderFactory` su `AwAnimeApp`. Aggiunte regole ProGuard mirate per Room/WorkManager/Startup/SavedState/Coil e inizializzazione `by lazy` crash-safe su `AwAnimeApp.container`.

## Novità v1.3.0 — Calendario Uscite, Notifiche Preferiti, Suite TV & Clean Code Hardening
- **Calendario Uscite Settimanali**: nuova tab **Uscite** collegata in tempo reale al palinsesto settimanale (`/api/calendar`) con selettore giorno (`Oggi`, giorni della settimana, `TBA`), filtri rapidi (`Tutti`, `SUB`, `ITA`, `Preferiti`), orari locali stimati, stato **Disponibile / In ritardo / In pausa** e avvio diretto degli episodi usciti.
- **Notifiche Locali Nuovi Episodi Preferiti**: worker periodico `WorkManager` configurabile in *Impostazioni → Notifiche Preferiti* (`1h / 3h / 6h / 12h` + tasto **"Controlla Preferiti ora"**) con supporto permesso `POST_NOTIFICATIONS` su Android 13+, baseline anti-spam al primo avvio e tap sulla notifica che apre direttamente la scheda dell'anime.
- **Integrazione Suite TV (`https://www.suitetv.app/it`)**:
  - Chip **"Traccia su Suite TV"** in ogni scheda anime, azione rapida nella Libreria e nella card fine episodio del player (apre direttamente l'app nativa Android `com.nicolasbordeaux.suitetv` tramite Android App Links, con fallback web).
  - Esportazione cronologia episodi completati in formato **Trakt JSON** compatibile con l'importatore integrato di **Suite TV** (*Impostazioni → Integrazione Suite TV → Esporta JSON*).
- **Architettura Clean Code, Sicurezza & Stabilità (unione miglioramenti PR #1 + PR #2)**:
  - **Sicurezza fail-closed**: `AppUpdater` blocca l'aggiornamento se `.sha256` o firma certificato mancano o non combaciano e limita gli host GitHub ai 4 domini ufficiali; `UrlSecurityPolicy` con regex ancorate anti-bypass su embed/DoH; `DohFallbackDns` con protezione IPv6 completa (`::ffff:0:0/96`, `::/96`, `100::/64`, NAT64 `64:ff9b::/96`); query GraphQL Anime-Skip parametrizzate con `variables` JSON.
  - **Zero I/O su Main Thread**: `JsonFileStore<T>` asincrono su `Dispatchers.IO` con salvataggio `.corrupt.bak`, backup SAF asincrono con limite anti-OOM 10 MB, merge import cronologia senza perdita degli episodi più vecchi, calcolo cache asincrono.
  - **Architettura modulare & Resilienza**: container DI `AppContainer` (eliminato `AwAnimeApp.instance`), `PlayerViewModel` + `PlayerOverlays`, `AnimeUnityParser` + `VixCloudExtractor` + `SkipTimeRemoteDataSource`, `DownloadWorker` (`WorkManager` foreground con ripresa HTTP `Range` e `call.cancel()` immediato), `NetworkMonitor` offline fast-fail, `HttpClients` con pool condiviso, `runCatchingCancellable`, `collectAsStateWithLifecycle` e workflow CI Android.

## Novità v1.2.3 — PiP Nativo Completo & Zone Gesture Sicure
- **Fix Picture-in-Picture (PiP)**:
  - Il video **non si mette più in pausa** entrando in finestra flottante (pausa spostata correttamente su `ON_STOP` anziché `ON_PAUSE`).
  - Aggiunti **controlli nativi direttamente nella finestra flottante PiP** (`-10s`, `Pausa / Riproduci`, `+10s`) con aggiornamento dinamico dell'icona e auto-PiP intelligente solo durante la riproduzione attiva.
- **Zone gesture Luminosità / Volume ergonomiche**:
  - Luminosità attiva solo nella fascia interna sinistra (`10%–35%` orizzontale, `18%–82%` verticale) e Volume solo nella fascia interna destra (`65%–90%` orizzontale, `18%–82%` verticale), lasciando liberi i bordi di sistema (tendina notifiche in alto, gesture Home/uscita in basso, gesture Indietro sui bordi esterni e area centrale neutra).

## Novità v1.2.2 — Motore Smart Skip Universale Multi-Sorgente
- **Fix definitivo falsi "Salta Sigla" su qualsiasi anime** (es. Ep. 1 senza sigla come *Chainsaw Man*, *Solo Leveling*, *Frieren*, *Demon Slayer*, o falsi ED precoci):
  - Nuovo motore `SkipTimeValidator` con **validazione incrociata in parallelo** tra **VixCloud** (priorità 1, audio-fingerprinted), **AniSkip v2** (durata esatta + consenso globale) e **Anime-Skip GraphQL** (lookup esatto tramite `anilistId`).
  - Controllo rigoroso sulla durata reale dell'episodio (`±12s`), eliminazione automatica di auto-conflitti, veto su episodi senza sigla e limiti strutturali/posizionali su Intro, Outro e Recap.
  - Su Ep. 1 con sorgente non verificata l'Auto-Skip non scatta alla cieca (mostra il tasto manuale) e il pulsante fluttuante **"Salta Sigla"** ora include una rapida **`✕`** per nasconderlo con 1 tocco.

## Novità v1.2.1 — Fix Definitivo Skip Rapidi HLS & Bugfix Suite
- **Fix critico streaming HLS reale (stop fallback MP4 + HTTP 503)**: impostato esplicitamente `MimeTypes.APPLICATION_M3U8` sugli URL `/playlist/<id>` di VixCloud (privi di estensione `.m3u8`) così Media3 usa davvero **`HlsMediaSource`** su `au-u1-01` (limite 16 connessioni) invece di ricadere di nascosto sull'MP4 (`au-d1-01`, limite 2 connessioni → `HTTP 503` dopo skip rapidi).
- **`ResilientStreamErrorPolicy` + auto-refresh token**: fino a 5 retry con backoff su `HTTP 503`/`429`, pool connessioni dedicato separato dai download in background, rinnovo automatico singolo del token conservando il minutaggio esatto e codice HTTP mostrato chiaramente in caso di errore.
- **Altri 7 bug risolti**: clamp sicuro dei seek entro `durationMs` (evita `HTTP 416`), fix chiusura stantia in `DisposableEffect` che salvava il progresso sul primo episodio dopo auto-avanzamento, fix audio residuo alla chiusura PiP (`ON_STOP`), `setAutoEnterEnabled` fluido su Android 12+, completamento garantito su `STATE_ENDED`, blocco auto-hide durante trascinamento Slider, deduplicazione chiavi Home anti-crash e controllo redirect hop in `AppUpdater`.

## Novità v1.2.0 — Sicurezza, Qualità & Nuove Funzionalità
### 🔒 Hardening & Sicurezza
- **Aggiornamenti verificati crittograficamente**: l'updater controlla solo host HTTPS fidati GitHub, verifica il checksum **SHA-256** del file `.apk.sha256` pubblicato nella release e controlla tramite `PackageManager` che il **certificato di firma digitale** dell'APK scaricato coincida con quello dell'app installata prima ancora di aprire l'installer Android.
- **HTTPS Strict + Network Security Config**: traffico in chiaro (`http://`) bloccato a livello OS e OkHttp, fiducia solo alle CA di sistema (nessun certificato utente MITM).
- **DNS-over-HTTPS anti-SSRF IPv4 + IPv6** con cache a TTL (10 min) e blocco rigoroso di indirizzi privati, loopback, link-local, ULA e CGNAT.
- **Isolamento cookie & allowlist domini**: client OkHttp separato senza cookie per domini terzi (`VixCloud`, `AniSkip`), validazione stretta di origini `animeunity.*` / `vixcloud.*` e controllo canonical path-traversal sui download.
- **R8 Minification & Resource Shrinking**: build Release offuscata, alleggerita e priva di log di debug, con regole di backup controllate (`backup_rules.xml` / `data_extraction_rules.xml`).

### ✨ Nuove Funzionalità & Miglioramenti
- **Preferiti / La mia Libreria**: aggiungi anime ai preferiti con il tasto cuore, carosello dedicato in Home e tab **Libreria** unificata (**Cronologia** + **Preferiti**).
- **Picture-in-Picture (PiP) nativo Android** + **Audio Focus & pausa automatica** allo scollegamento cuffie Bluetooth/cavo e al passaggio in background.
- **Backup & Ripristino Locale (JSON)**: esporta e importa Cronologia, Preferiti e Impostazioni in un clic via Storage Access Framework (zero account richiesti).
- **Ricerca & UX**: **Pull-to-Refresh** nativo in Home, filtri rapidi sui risultati di ricerca (`Tutti`, `SUB`, `ITA`, `In corso`, `Finiti`), cronologia ricerche persistente, tasto **Riprova** sui download falliti, **Download solo su Wi-Fi**, pulizia cache, pulsante **Condividi** e link esterni **AniList / MyAnimeList**.

## Funzionalità Core (`v1.0` – `v1.1`)
- **Smart Skip OP/ED (stile Netflix)** con timestamp reali VixCloud + fallback AniSkip API v2, pulsante fluttuante **"Salta Sigla"** e Auto-Skip opzionale con **"Annulla"**.
- **Material You 3 Expressive** (colori dinamici Android 12+, tema Sistema/Scuro/Chiaro, Hero Carousel) e **nuova icona Torii + Play** con supporto Android 13+ **Icone a tema** (`<monochrome>`).
- **Player 1080p FHD HLS** con swipe verticali Luminosità/Volume, Drawer Episodi, Blocco Schermo e countdown **"Prossimo episodio tra 5s"**.
- **Aggiornamenti Automatici In-App** da GitHub Releases (`Carloj005/aw-android`).

## Compilazione APK in locale
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```
Gli APK vengono generati in:
- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`
