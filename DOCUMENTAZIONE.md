# JobFinder – Documentazione tecnica

Questo file è il riferimento tecnico (API, configurazione, sicurezza, test). La presentazione dell'app con le schermate è nel [README](README.md).

| Strato    | Tecnologia                                   | Porta host |
|-----------|----------------------------------------------|------------|
| Frontend  | React 19 + Vite, servito da nginx            | 3000       |
| Backend   | Java 21, Spring Boot 4.1, Spring Security (sessione su cookie HttpOnly) | 8080     |
| Database  | PostgreSQL 16 (schema gestito con Flyway)    | 5434       |
| Mailpit   | Cattura le email simulate (pagina web)       | 8025       |

## Avvio con Docker

```bash
cp .env.example .env   # solo la prima volta, poi modifica password e JWT_SECRET
docker compose up -d --build
```

Apri http://localhost:3000. Le porte sono pubblicate solo su `127.0.0.1` (questo computer): per aprirle alla rete
locale imposta `BIND_ADDRESS=0.0.0.0` nel file `.env`, sapendo che l'accesso passa solo dalla password dell'utente.
Le email simulate si leggono su http://localhost:8025 (Mailpit).
Il backend gira nel fuso `Europe/Rome` (variabile `TZ` in `docker-compose.yml`): orari salvati, orari mostrati e ora
del riepilogo email seguono quel fuso.

## Primo amministratore

Nel codice non ci sono utenti né password predefinite. Al primo avvio, se nel database non esiste nessun amministratore,
il backend ne crea uno (classe `AdminBootstrap`) con le variabili `ADMIN_USERNAME`, `ADMIN_EMAIL` e `ADMIN_PASSWORD`
(file `.env`):

- **sviluppo**: se `ADMIN_PASSWORD` è vuota viene generata una password casuale, scritta una sola volta nel log
  (`docker compose logs backend`, riquadro "PRIMO AVVIO");
- **produzione**: `ADMIN_PASSWORD` è obbligatoria (almeno 12 caratteri, con una lettera e una cifra), altrimenti il
  backend non parte; dopo il primo avvio toglila dal file `.env.prod`;
- in entrambi i casi il portale chiede di cambiare la password al primo accesso (`ADMIN_MUST_CHANGE_PASSWORD=false` per evitarlo).

Il login accetta sia lo username sia l'email. Non c'è registrazione pubblica: i nuovi utenti li crea l'amministratore
(menu **Utenti**) con una password temporanea, che va cambiata al primo accesso.

## API

| Metodo | Path              | Auth   | Descrizione                         |
|--------|-------------------|--------|-------------------------------------|
| POST   | `/api/auth/login` | no     | `{username, password}` → imposta i cookie di sessione e risponde `{token, tokenType, expiresIn, user}` (il `token` serve a strumenti e Swagger: il portale usa i cookie) |
| POST   | `/api/auth/refresh` | cookie + CSRF | Rinnova la sessione (il cookie di rinnovo ruota a ogni uso) → `user` |
| POST   | `/api/auth/logout` | no | Revoca il rinnovo e cancella i cookie → 204 |
| GET    | `/api/auth/me`    | cookie o Bearer | Dati dell'utente loggato (con `mustChangePassword`) |
| POST   | `/api/auth/change-password` | cookie o Bearer | `{currentPassword, newPassword}` → apre una nuova sessione (le vecchie non valgono più) |
| GET    | `/api/ai/status` | cookie o Bearer | Stato delle funzioni con IA, consenso dell'utente, uso giornaliero |
| PUT    | `/api/ai/consent` | cookie o Bearer | `{granted}`: dà o revoca il consenso all'invio di testo al servizio di IA |
| POST   | `/api/auth/forgot-password` | no | `{login}` (username o email): invia il link di recupero; risposta sempre uguale |
| GET    | `/api/auth/reset-password/check?token=` | no | Verifica il link → `{username}` |
| POST   | `/api/auth/reset-password` | no | `{token, newPassword}` |
| PUT    | `/api/profile` | Bearer | `{firstName, lastName, email}` |
| GET / PUT | `/api/candidate/profile` | cookie o Bearer | Profilo candidato (titolo, riepilogo, esperienze, competenze, lingue, anni, ruoli e località desiderati, lavoro da remoto) |
| GET    | `/api/candidate/cv` | cookie o Bearer | Elenco dei CV (corrente e storico) |
| POST   | `/api/candidate/cv` | cookie o Bearer | Carica un CV (`multipart`, campo `file`; PDF o DOCX, massimo 5 MB) |
| GET    | `/api/candidate/cv/{id}/text`, `/file` | cookie o Bearer | Testo estratto, oppure il file originale (download) |
| PUT / DELETE | `/api/candidate/cv/{id}/current`, `/api/candidate/cv/{id}` | cookie o Bearer | Imposta il CV corrente; elimina un CV |
| GET    | `/api/candidate/skills/alias-suggestions` | cookie o Bearer | Alias suggeriti per le competenze del profilo (nessuna IA, **non salva nulla**) |
| POST   | `/api/candidate/profile/draft` | cookie o Bearer | Bozza del profilo dal CV corrente (usa l'IA, serve il consenso): **non salva nulla** |
| GET / POST | `/api/letters` | cookie o Bearer | Elenco delle lettere (`?adId=` per un annuncio); genera una lettera `{adId, language: it/en, tone: FORMAL/DIRECT/WARM, notes}` |
| GET / PUT / DELETE | `/api/letters/{id}` | cookie o Bearer | Legge, modifica `{content}` o elimina una lettera |
| GET / POST | `/api/evaluations` | cookie o Bearer | Elenco delle valutazioni del CV (`?adId=`); crea una valutazione del CV corrente rispetto a un annuncio `{adId}` (sostituisce la precedente dello stesso annuncio e CV) |
| GET / DELETE | `/api/evaluations/{id}` | cookie o Bearer | Legge (requisiti, prove, suggerimenti, leggibilità) o elimina una valutazione |
| GET | `/api/evaluations/readability` | cookie o Bearer | Controlli di leggibilità del CV corrente: nessuna IA, nessun consenso necessario |
| DELETE | `/api/candidate` | cookie o Bearer | Elimina CV, profilo, lettere, valutazioni, preferenze della classifica e cache dell'IA dell'utente |
| GET    | `/actuator/health`| no     | Stato del backend                   |
| GET    | `/api/geo/countries` | Bearer | Paesi selezionabili (Italia + Europa) |
| GET    | `/api/geo/countries/{code}/regions` | Bearer | Regioni di un paese (per ora solo Italia) |
| GET    | `/api/geo/regions/{id}/provinces` | Bearer | Province di una regione |
| GET    | `/api/sources` | Bearer | Fonti di annunci disponibili |
| GET    | `/api/robots` | Bearer | Robot dell'utente loggato |
| GET    | `/api/robots/{id}` | Bearer | Dettaglio di un robot |
| POST   | `/api/robots` | Bearer | Crea un robot (parametri, area geografica, fonti, siti da monitorare) |
| PUT    | `/api/robots/{id}` | Bearer | Modifica un robot; i siti vengono sincronizzati (per `id`) |
| PATCH  | `/api/robots/{id}/status` | Bearer | `{active}`: mette in pausa o riattiva |
| POST   | `/api/robots/{id}/duplicate` | Bearer | Duplica il robot (la copia parte in pausa) |
| DELETE | `/api/robots/{id}` | Bearer | Elimina il robot |
| POST   | `/api/robots/{id}/runs` | Bearer | "Esegui ora": avvia un'esecuzione in background (202; 409 se è già in corso) |
| GET    | `/api/robots/{id}/runs` | Bearer | Ultime 20 esecuzioni con l'esito per fonte |
| GET    | `/api/robots/{id}/runs/{runId}` | Bearer | Dettaglio di un'esecuzione (usato per seguirne l'avanzamento) |
| GET    | `/api/robots/{id}/ads?limit=50` | Bearer | Ultimi annunci trovati dal robot |
| GET    | `/api/ads` | Bearer | Ricerca negli annunci dei robot dell'utente. Parametri facoltativi: `q` (testo, ogni parola vale come prefisso), `robotId`, `source`, `days`, `remote` (true/false), `location`, `state` (`active` = tutti tranne gli scartati, default; `new` = non ancora visti; `saved`; `applied` = con candidatura; `dismissed` = scartati), `sort` (`date`, `relevance`, `found`, `status` = ultima modifica della candidatura, `score` = punteggio personale, con la spiegazione di ogni annuncio nel campo `scores`), `page` (da 0), `size` (max 100) |
| GET    | `/api/ads/counts` | Bearer | Numero di annunci per stato: `{active, fresh, saved, applied, dismissed}` |
| GET    | `/api/ads/{id}` | Bearer | Dettaglio di un annuncio con i robot che l'hanno trovato e lo stato personale |
| GET    | `/api/ads/{id}/score` | Bearer | Punteggio personale 0-100 dell'annuncio con il contributo di ogni criterio (Fase 6; nessuna IA) |
| GET / PUT | `/api/ranking/settings` | Bearer | Pesi dei criteri (0-5), contratti graditi e stipendio minimo annuo `{weights, wantedContracts, minSalaryYear}`; i pesi omessi restano invariati |
| PATCH  | `/api/ads/{id}/state` | Bearer | `{seen, saved, dismissed, note, applicationStatus}` (campi assenti invariati). `applicationStatus`: `APPLIED`, `INTERVIEW`, `OFFER`, `REJECTED`, `""` per toglierla; `note` `""` la cancella (max 5000 caratteri) |
| POST   | `/api/ads/mark-seen?robotId=` | Bearer | Segna come visti tutti gli annunci nuovi (facoltativo: solo di un robot) |

### Stato personale degli annunci (Fase 5)

Ogni utente ha il proprio stato per annuncio (tabella `user_ad_states`, migrazione V12):
- **Nuovo** = non ancora visto: si toglie aprendo il dettaglio, cliccando "Vai all'annuncio", con qualsiasi azione
  o con "Segna tutti come visti".
- **Salvato**, **Scartato**, **nota** e **candidatura** (Candidato → Colloquio → Offerta / Rifiutato, con data della
  candidatura e dell'ultimo cambio). Scartare toglie il "salvato"; salvare o candidarsi toglie lo "scartato".
- Gli annunci scartati non ricompaiono nella ricerca né nell'attività dei robot, nemmeno se un robot li ritrova:
  restano solo nella scheda "Scartati", da cui si ripristinano.
- Gli annunci salvati o con una candidatura restano visibili anche se il robot viene eliminato e non vengono
  cancellati dalla pulizia notturna.
- Interfaccia: schede Tutti / Nuovi / Salvati / Candidature / Scartati in cima agli annunci, azioni Salva e Scarta su
  ogni scheda, stato della candidatura e note nel dettaglio, pagina **Candidature** (`/applications`) con le
  colonne per stato.

La ricerca testuale usa il full-text di PostgreSQL (migrazione V7), configurazione `simple`
perché gli annunci sono in più lingue. Pesi: titolo, poi azienda e località, poi descrizione.

## Motore dei robot (Fasi 2 e 4)

- Codice in `backend/src/main/java/com/jobfinder/engine`. Ogni fonte è un connettore (`JobSourceConnector`).
  Per aggiungerne una basta creare una nuova classe: il motore la riconosce in automatico.
- Fonti che scaricano un elenco completo (filtrato poi dal motore): **Remotive** e **Arbeitnow** (senza chiave).
- Fonti interrogate con la ricerca del robot (parole chiave e zona): **Adzuna**, **Jooble**, **Subito.it**,
  **LinkedIn** (`RobotQueryConnector`). Adzuna e Jooble richiedono le chiavi API, da inserire in **Impostazioni → Fonti**;
  senza chiavi vengono "saltate" con il motivo.
  - **Adzuna**: 2 pagine da 50 annunci, ultimi 30 giorni, cache di 1 ora per ricerca. Zona: provincia (raggio 30 km)
    oppure regione. La descrizione dell'API è un estratto.
  - **Jooble**: chiave per paese (quella italiana si chiede su it.jooble.org). Le richieste vanno a
    `POST https://it.jooble.org/api/<chiave>` come da documentazione Jooble (se rifiuta la chiave si prova jooble.org). Una richiesta da 50 annunci per
    ricerca, cache di 3 ore. Il piano gratuito concede 100 richieste al giorno: il contatore è salvato nel
    database e il portale si ferma a 90.
- Ogni connettore scarica l'elenco completo della fonte e lo tiene in cache, condiviso tra tutti i robot:
  Remotive al massimo ogni 6 ore (la fonte chiede massimo ~4 richieste al giorno), Arbeitnow ogni ora
  (3 pagine, 900 annunci). Il filtro avviene nel motore (`AdMatcher`):
  - **parole chiave:** almeno una nel titolo, tutte presenti tra titolo, tag e descrizione;
  - **parole escluse:** cercate nel titolo;
  - **lavoro da remoto;**
  - **località:** paese, regione o provincia, riconosciuti nel testo anche in altre lingue e tramite le principali città;
  - **contratto:** escluso solo se chiaramente incompatibile.
- **Subito.it** (fonte `SUBITO`, codice in `engine/site/SubitoScraper.java`). Si sceglie nel robot con la sua casella, come le altre fonti.
  - Il robot costruisce la ricerca nella categoria Lavoro: parole chiave in `q`, regione e
    provincia nel percorso, es. `https://www.subito.it/annunci-lazio/vendita/offerte-lavoro/roma/?q=java+developer`
    (sottocategoria "Offerte di lavoro": niente inserzioni "cerco lavoro")
    (senza regione: `annunci-italia`). Se Subito non riconosce la provincia (404) prova la regione, poi tutta Italia.
  - Funziona anche come sito da monitorare: si incolla l'indirizzo di una ricerca Subito nella categoria Lavoro.
  - Si leggono fino a 5 pagine di risultati (circa 150 annunci), fermandosi prima
    se i risultati finiscono. Il limite è `app.subito.max-pages` in `application.yml` (variabile `SUBITO_MAX_PAGES`).
    Cache di 30 minuti per ricerca e almeno 5 secondi tra due richieste: una ricerca di 5 pagine dura circa 25 secondi. Si tengono solo le "offerte di lavoro": le inserzioni "cerco lavoro" dei privati vengono scartate.
  - **Fonte spenta di default.** Il robots.txt di Subito vieta l'accesso automatico e la paginazione senza il loro
    permesso: accendila (Impostazioni → Fonti) solo se ce l'hai, sotto la tua responsabilità e nel rispetto dei
    termini del sito.
  - `job_sources.enabled` resta l'interruttore generale della fonte: se è `FALSE` Subito sparisce dal modulo
    e viene saltato anche dai robot che l'avevano già scelto. Si cambia da Impostazioni → Fonti.
- **LinkedIn** (fonte `LINKEDIN`, codice in `engine/connector/LinkedInConnector.java`). Si sceglie nel robot con la
  sua casella, come Subito; si accende e spegne da Impostazioni → Fonti, dove c'è anche "Prova connessione".
  - Pagina 1: la ricerca pubblica `https://it.linkedin.com/jobs/search?keywords=…&location=…` (circa 60 offerte,
    ultimi 30 giorni); pagine successive: l'elenco "altri risultati" di LinkedIn con il parametro `start`.
  - Fino a 10 pagine per ricerca (`app.linkedin.max-pages`, variabile
    `LINKEDIN_MAX_PAGES`). Almeno 5 secondi tra due richieste, cache di 1 ora, User-Agent dichiarato
    (`LINKEDIN_USER_AGENT`). Se LinkedIn limita le richieste (429) o chiede il login, il robot si ferma e tiene
    gli annunci già letti; nessun tentativo di aggirare i blocchi. Nella prova reale (java, Roma) il limite è
    arrivato a pagina 6, dopo 96 annunci.
  - Zona: si scrive sempre "provincia, regione, Italia", perché a testo libero LinkedIn sbaglia ("Roma" = Roma
    in Texas, "Milano, Lombardia" = Boltiere). Per Roma si usa il geoId `90009956`. Se LinkedIn capisce un altro
    posto (lo si legge nel titolo della pagina), si ripiega sulla regione e poi sull'Italia.
  - L'elenco di LinkedIn non contiene la descrizione: un annuncio passa il filtro solo se una parola chiave è
    nel titolo (le offerte che la citano solo nel testo vengono scartate).
  - **Fonte spenta di default.** Il robots.txt di LinkedIn vieta l'accesso automatico senza il loro permesso:
    accendila solo se ce l'hai, sotto la tua responsabilità e nel rispetto dei termini del sito.
- **Indeed**: non è una fonte. Il robots.txt vieta le pagine di ricerca e la ricerca risponde con un controllo
  anti-bot (403 "Security Check"), che il portale non aggira.
- Della descrizione si salvano solo i primi 1500 caratteri; ogni annuncio rimanda alla fonte originale.
- Le esecuzioni rimaste "in corso" dopo un riavvio vengono chiuse come fallite all'avvio del backend.

Ogni utente vede e modifica solo i propri robot: per quelli di altri l'API risponde 404.

## Siti da monitorare (Fase 4)

- Ogni sito del robot viene letto da un lettore dedicato se esiste (oggi Subito.it), altrimenti dal
  **lettore generico** (`engine/site/GenericSiteScraper.java`, fonte `SITE` "Siti monitorati"), che riconosce:
  1. feed **RSS/Atom** di offerte;
  2. dati strutturati **JSON-LD `JobPosting`** (quelli pubblicati per Google Jobs), anche in `@graph` o `ItemList`;
  3. pagine elenco senza dati strutturati: segue fino a 15 link alle singole offerte dello stesso sito
     (stessa sezione dell'indirizzo, con un codice nel percorso) e ne legge il `JobPosting`.
     Esempio provato: `https://www.randstad.it/offerte-lavoro/`.
- Prima di ogni pagina, anche dopo un reindirizzamento, si controlla il **robots.txt** del sito (RFC 9309).
  Se il sito non permette la lettura, il sito viene saltato con il motivo e segnato in errore nel robot.
- 2 secondi tra due richieste allo stesso sito, cache di 1 ora per indirizzo.
- Se la pagina non contiene offerte riconoscibili, l'errore lo spiega e, se il sito ha un feed RSS, lo suggerisce.

## Esecuzioni automatiche, doppioni e pulizia (Fase 4)

- **Scheduler** (`RobotScheduler`): ogni minuto avvia i robot attivi la cui ultima esecuzione è più vecchia
  della frequenza scelta, al massimo 5 per giro. Si spegne da Impostazioni.
- **Doppioni**: ogni annuncio ha una `dedup_key` (titolo + azienda + città normalizzati). Se un robot ha già
  lo stesso annuncio da un'altra fonte, il secondo non gli viene collegato.
- **Pulizia** (`AdCleanupService`, ogni notte alle 3:30 o con "Esegui pulizia ora"): elimina gli annunci che
  nessun robot ritrova da più di N giorni (default 90) e lo storico delle esecuzioni più vecchio di N giorni.

## Impostazioni (solo admin)

| Metodo | Path | Descrizione |
|--------|------|-------------|
| GET  | `/api/admin/settings` | Fonti (attiva, chiavi configurate con le sole ultime 4 cifre, uso) e impostazioni generali |
| PUT  | `/api/admin/settings/sources/{code}` | `{enabled, credentials: {campo: valore}}`; campo assente = invariato, `""` = cancella |
| POST | `/api/admin/settings/sources/{code}/test` | Ricerca di prova ("developer", Italia) senza cache |
| PUT  | `/api/admin/settings/general` | `{schedulerEnabled, retentionDays}` |
| POST | `/api/admin/settings/cleanup` | Esegue subito la pulizia |
| GET  | `/api/admin/settings/smtp` | Parametri SMTP (password mai restituita: solo le ultime 4 cifre) e `simulated` |
| PUT  | `/api/admin/settings/smtp` | `{host, port, username, password, from, security}` (`STARTTLS`, `SSL`, `NONE`); `password` null = invariata; host vuoto = svuota tutto e torna a Mailpit |
| POST | `/api/admin/settings/smtp/test` | `{to}` (facoltativo, default l'email dell'admin): invia un'email di prova |

Le chiavi API sono salvate nella tabella `app_settings` cifrate con AES-256-GCM. La chiave di cifratura è
`SETTINGS_ENCRYPTION_KEY` nel file `.env` (base64 di 32 byte, `openssl rand -base64 32`). Se la cambi,
le chiavi già salvate vanno reinserite.

## Notifiche e panoramica (Fase 6)

- **Email:** se l'host SMTP nelle Impostazioni è vuoto, tutte le email vanno a **Mailpit** (container
  `jobfinder-mailpit`) e non raggiungono nessuno. Compilando l'SMTP partono davvero; la password è cifrata come
  le chiavi API. Codice in `backend/.../mail`.
- **Campanella** (in alto nella barra laterale): notifica quando un robot trova annunci nuovi (porta agli annunci
  nuovi di quel robot) e quando un robot fallisce **3 volte di fila** (una sola volta per serie di errori; le
  esecuzioni "saltate" non interrompono la serie). Si tengono le ultime 200 notifiche per utente.
- **Riepilogo giornaliero** per email: ogni 10 minuti il portale controlla chi ha superato l'ora scelta e non l'ha
  ancora ricevuto oggi; contiene, per robot, gli annunci trovati dall'ultimo riepilogo non ancora visti né
  scartati (10 per robot, poi un link). Senza annunci nuovi non parte. Dalla pagina **Notifiche** l'utente lo
  attiva o spegne, sceglie l'ora, attiva gli avvisi sui robot in errore e può farselo inviare subito.
- **Panoramica** (`/dashboard`): annunci nuovi da vedere, trovati oggi, salvati, candidature, robot attivi,
  annunci trovati per giorno (14 giorni), annunci per fonte (30 giorni), candidature per stato, ultime
  esecuzioni e robot con errori di fila.

| Metodo | Path | Descrizione |
|--------|------|-------------|
| GET  | `/api/notifications?limit=20` | Ultime notifiche e numero di non lette |
| GET  | `/api/notifications/unread-count` | Solo il numero di non lette (la campanella lo chiede ogni minuto) |
| POST | `/api/notifications/{id}/read` | Segna una notifica come letta |
| POST | `/api/notifications/read-all` | Segna tutte come lette |
| GET/PUT | `/api/notifications/settings` | Preferenze: `{emailDigest, digestHour (0-23), emailFailures}` |
| POST | `/api/notifications/digest/send` | Invia subito il riepilogo |
| GET  | `/api/dashboard` | Dati della Panoramica |

## Utenti e amministrazione (Fase 7)

- **Creazione utenti** (solo admin): JobFinder genera una password temporanea (es. `Kx7m-Pq4r-Tz9w`), la mostra una
  sola volta e, se richiesto, la invia per email. Al primo accesso l'utente deve sceglierne una sua: finché non lo fa
  il backend risponde 403 `PASSWORD_CHANGE_REQUIRED` a tutto tranne `/api/auth/me` e `/api/auth/change-password`.
- **Regole password**: almeno 8 caratteri, almeno una lettera e una cifra, diversa dallo username.
- **Cambio password** (Profilo) e **reset dell'admin**: invalidano i token già emessi (`password_changed_at`), quindi
  le altre sessioni aperte vengono chiuse.
- **Password dimenticata**: link via email valido 60 minuti e usabile una volta (nel database c'è solo l'hash SHA-256
  del token); al massimo 3 richieste l'ora per utente; la risposta non rivela se l'utente esiste.
- **Disattivazione**: l'utente non può più accedere (anche con un token già emesso) e i suoi robot vanno in pausa.
  L'admin non può disattivare sé stesso né togliersi il ruolo, e deve restare almeno un admin attivo.
- **Monitoraggio** (menu Esecuzioni): esiti delle ultime 24 ore, esecuzioni in corso, robot che falliscono di fila,
  stato di ogni fonte negli ultimi 7 giorni ed elenco delle esecuzioni di tutti gli utenti, con filtri.

| Metodo | Path | Descrizione |
|--------|------|-------------|
| GET  | `/api/admin/users` | Utenti con ultimo accesso e numero di robot |
| POST | `/api/admin/users` | `{username, email, firstName, lastName, role, sendEmail}` → utente + `temporaryPassword` |
| PUT  | `/api/admin/users/{id}` | `{email, firstName, lastName, role, enabled}` |
| POST | `/api/admin/users/{id}/reset-password` | `{sendEmail}` → nuova `temporaryPassword` |
| GET  | `/api/admin/runs?status=&username=&limit=50` | Monitoraggio globale delle esecuzioni |

## Qualità e rilascio (Fase 8)

### Sessione e cookie

- Il portale non conserva nessun token in `localStorage`: il login imposta tre cookie.
  `jf_session` (accesso, 30 minuti) e `jf_refresh` (rinnovo, 14 giorni scorrevoli, massimo 30 dal login, valido solo per
  `/api/auth`) sono **HttpOnly**, quindi JavaScript non può leggerli; `XSRF-TOKEN` è leggibile di proposito.
- Le richieste che modificano dati, autenticate dal cookie, devono ripetere il valore di `XSRF-TOKEN` nell'intestazione
  `X-XSRF-TOKEN` (protezione CSRF a doppio invio). Con `Authorization: Bearer` non serve.
- Il token di rinnovo si sostituisce a ogni uso. Se un token già usato ricompare dopo 10 secondi, si presume un furto e
  l'intera sessione viene revocata. Cambio password, reset dell'admin e disattivazione chiudono le sessioni aperte.
- In produzione i cookie hanno il flag `Secure` (solo HTTPS): `SESSION_COOKIE_SECURE=true` è il valore predefinito di `prod`.
- Controllo del percorso browser → nginx → backend: `sh scripts/smoke-test.sh` (chiede la password; prova
  `localhost` e `127.0.0.1`).

### Funzioni con IA

Spente di default (`AI_PROVIDER=none`): il portale funziona per intero senza. Con `AI_PROVIDER=claude` e
`APP_ANTHROPIC_API_KEY` nelle variabili d'ambiente (mai nel codice) l'utente deve prima dare il consenso (`/api/ai/consent`), perché
il testo di annunci e CV lascia il portale. Ci sono una quota giornaliera per utente (`AI_DAILY_LIMIT_PER_USER`), un
budget mensile complessivo (`AI_MONTHLY_BUDGET_USD`), il registro di token e costi e una cache: la stessa richiesta non
viene pagata due volte. I testi di annunci e CV sono trattati come dati non fidati. Le funzioni attive sono la bozza del
profilo e le lettere (Fase 4); la valutazione del CV rispetto a un annuncio arriva con la Fase 5 (sotto). Revocare il consenso cancella le risposte in cache.
Chiamata all'API di Anthropic: `anthropic-version` predefinita `2026-10-21` (`AI_CLAUDE_API_VERSION`), richiesta in HTTP/1.1 con `Content-Length`.

**Provider alternativo: OpenAI.** Con `AI_PROVIDER=openai` e `OPENAI_API_KEY` nelle variabili d'ambiente il portale usa l'API Responses di OpenAI
(`POST /v1/responses`, `store: false`). Modello predefinito `gpt-6.1-terra` (`AI_OPENAI_MODEL`), livello di ragionamento `none`
(`AI_OPENAI_REASONING_EFFORT`: i token di ragionamento si pagano come output e consumerebbero il tetto della risposta). I prezzi usati per il
registro dei costi (0,50 $ in ingresso e 2,50 $ in uscita per milione di token) si cambiano con `AI_OPENAI_PRICE_INPUT` e
`AI_OPENAI_PRICE_OUTPUT` se cambi modello. Il consenso dell'utente è separato per provider: passando da uno all'altro va dato di nuovo.
Per tenere la spesa sotto un tetto (per esempio 5 euro) imposta `AI_MONTHLY_BUDGET_USD` con un margine (per esempio 4) e, se il tuo account
lo permette, un limite anche nelle impostazioni di fatturazione di OpenAI.

### Lettere di presentazione e bozza del profilo (Fase 4)

Servono `AI_PROVIDER=claude` con `APP_ANTHROPIC_API_KEY` (oppure `AI_PROVIDER=openai` con `OPENAI_API_KEY`) nelle variabili d'ambiente e il consenso dell'utente (riquadro nella pagina). Senza, il resto del portale funziona.

- **Lettere** (menu *Lettere*; dal dettaglio di un annuncio, «Scrivi la lettera»): l'IA riceve la descrizione dell'annuncio (quella completa, fino a 6.000 caratteri, se il portale l'ha raccolta; altrimenti l'estratto), il testo del CV corrente
  (primi 20.000 caratteri) e il profilo (titolo, riepilogo, esperienze, competenze, lingue, anni). Le preferenze (ruoli, località, remoto) non partono.
  Lingua italiano o inglese, tre toni, indicazioni facoltative (500 caratteri). Il **nome** non viene inviato: la lettera si chiude con un segnaposto
  che il portale sostituisce con nome e cognome del tuo utente (se mancano: «[Nome e cognome]»).
- Le regole del prompt vietano di inventare fatti; la lettera resta una **bozza da rileggere**. Si può modificare, copiare, scaricare in `.txt`,
  rigenerare («Nuova versione», conta come una richiesta) ed eliminare. Massimo 200 lettere per utente.
- Il testo è **cifrato** nel database (AES-256-GCM, legato a utente e lettera). Di ogni lettera restano titolo, azienda e indirizzo dell'annuncio anche
  quando la pulizia periodica cancella l'annuncio.
- **Bozza del profilo** (pagina *CV e profilo*): propone titolo, riepilogo, esperienze, competenze, lingue e anni dal CV corrente. La bozza finisce nel
  modulo e **non è salvata** finché non premi «Salva il profilo»; i campi che la bozza non ricava restano come sono, e le preferenze non si toccano.
  Il profilo non è cifrato: togli dalla bozza eventuali recapiti.
- Limiti: ogni generazione conta nella quota giornaliera (`AI_DAILY_LIMIT_PER_USER`) e nel budget mensile; una richiesta identica già fatta si risolve dalla cache.
- La risposta dell'IA è solo testo: non fa partire nessuna azione (invii, candidature).

### Valutazione del CV rispetto a un annuncio (Fase 5)

- Dal dettaglio di un annuncio, «Valuta il CV» (menu *Valutazioni CV*). **Non esiste un punteggio ATS**: nessuno conosce l'algoritmo dei singoli ATS,
  quindi si misurano solo cose verificabili e per ognuna si mostra la prova.
- **Leggibilità del file** (nessuna IA, anche in *CV e profilo*): formato e peso, testo estraibile, caratteri illeggibili o decorativi, lettere
  spaziate, numero di pagine, email e telefono, sezioni riconoscibili (Esperienza, Formazione, Competenze), date. Ogni controllo è A posto, Attenzione o
  Problema, con ciò che è stato visto e cosa fare. Non si giudicano colonne, tabelle o caselle di testo: si guarda il testo, non l'impaginazione.
- **Requisiti dell'annuncio**: l'IA riceve **solo il testo dell'annuncio** (il CV e il profilo non escono dal portale) e ne elenca i requisiti
  (richiesti o graditi, con le forme in cui possono comparire e la frase dell'annuncio da cui nascono). Il programma **scarta** ogni requisito la cui frase
  non compare davvero nell'annuncio e lo dichiara.
- **Copertura**: il confronto con il CV lo fa il programma, a parole intere e senza distinguere maiuscole e accenti. Ogni requisito è «Nel CV» (con il
  brano), «Solo nel profilo» o «Non trovato» (con le forme cercate). Il riepilogo sono conteggi («2 su 4 requisiti richiesti compaiono nel CV»), non una percentuale.
- **Suggerimenti** generati dal programma, non dall'IA, ognuno con la frase dell'annuncio o l'osservazione da cui nasce; per un requisito mancante
  dicono di scriverlo solo se lo si possiede.
- Limiti dichiarati: si legge la **descrizione completa** dell'annuncio se il portale l'ha raccolta (fino a 8.000 caratteri; Fase 6.1), altrimenti l'estratto
  di circa 1.500 caratteri. Quanto testo c'è dipende dalla fonte: alcune danno l'annuncio intero, altre solo un'anteprima, e i requisiti scritti oltre
  non si vedono. La corrispondenza è di forma (non misura livello né anni): un sinonimo che non è nel profilo, nemmeno come alias, dà «Non trovato».
- Il risultato è **cifrato** nel database (AES-256-GCM, legato a utente e valutazione); restano in chiaro solo titolo, azienda e indirizzo dell'annuncio e i
  conteggi. Rivalutare lo stesso annuncio con lo stesso CV sostituisce la valutazione (a CV invariato la risposta dell'IA è in cache); massimo 200 per utente.

### Classifica delle offerte (Fase 6)

- Menu **Classifica**: scegli quanto conta ciascuno di 7 criteri (peso da 0 = escluso a 5) e, negli *Annunci*, ordina per **Punteggio personale**.
  Ogni annuncio mostra il punteggio (0-100) e **da cosa deriva**: per ogni criterio il peso, i punti e ciò che è stato trovato. Funziona **senza IA**
  e senza consenso: il calcolo lo fa il programma e non invia nulla a servizi esterni.
- Criteri: **competenze** (quante di quelle del profilo compaiono nel titolo o nella descrizione; con 5 in comune si ha il valore pieno, così un
  profilo ampio non penalizza), **ruolo** (parole dei ruoli desiderati nel titolo; nella descrizione valgono la metà), **zona**, **lavoro da remoto**
  (sede, ibrido, remoto), **contratto** (tipi graditi), **stipendio** (minimo annuo) e **freschezza** (zero dopo 30 giorni). Competenze, ruoli, zone e
  preferenza sul remoto si leggono dal profilo; contratti e stipendio minimo si scelgono nella pagina Classifica.
- Punteggio = 100 × Σ(peso × valore) / Σ(pesi dei criteri valutabili). Un criterio **non valutabile** per quell'annuncio (dato mancante nell'annuncio o
  nel profilo, retribuzione non chiara, annuncio da remoto per la zona…) non conta né a favore né contro e si vede come tale; sotto il titolo si legge
  «Calcolato su N dei M criteri attivi». Con pochi criteri valutabili il numero poggia su pochi dati.
- Lo stipendio si legge solo in euro e solo se chiaro (annuo, mensile ×12, oppure un importo da 10.000 in su senza periodo); importi orari o
  giornalieri, valute diverse o più di due importi restano «non valutabili». Lordo o netto non si distinguono.
- Il punteggio **non si salva**: si ricalcola a ogni richiesta da profilo, pesi e testo, quindi non resta mai indietro. Si classificano al massimo
  `app.ranking.max-ads` annunci (1000, i più recenti tra quelli che rispettano i filtri); gli altri si contano e la pagina lo dichiara.
- Si legge la descrizione completa (fino ai primi 6.000 caratteri) se l'annuncio è stato raccolto dopo la migrazione V16, altrimenti l'estratto.
- È uno strumento per ordinare, non un giudizio: non dice quanto un lavoro è buono né quante probabilità hai di essere scelto. Il confronto è di
  forma: un sinonimo non scritto nel profilo non si riconosce.
- Le preferenze (pesi, contratti, stipendio minimo) stanno nella tabella `ranking_preferences` (migrazione V20), in chiaro, e si cancellano con
  «Elimina tutti i miei dati di candidato».

### Affinità semantica (Fase 7, facoltativa)

- Un ottavo criterio della classifica, **Affinità semantica**, confronta il *significato* del testo dell'annuncio con quello del profilo, anche con
  parole diverse. Parte **escluso** (peso 0): lo attivi tu dalla pagina Classifica. Senza consenso e senza peso il portale non invia nulla.
- Usa gli *embeddings* di OpenAI (`text-embedding-3-small`, circa 0,02 $ per milione di token: qualche centesimo per mille annunci) con la stessa chiave
  `OPENAI_API_KEY`; funziona anche con `AI_PROVIDER=none`. Il **consenso** è separato da quello dell'IA di testo (scopo `EMBEDDINGS_OPENAI`).
- Che cosa parte, solo con consenso e solo premendo **Calcola le affinità**: del profilo titolo, ruoli, nomi delle competenze (mai gli alias) e
  riepilogo; di ogni annuncio titolo e primi 3.000 caratteri della descrizione. Non partono CV, esperienze, nome, email, zone, stipendio.
- I vettori stanno in PostgreSQL come array di numeri (tabelle `ad_embeddings` e `profile_embeddings`, migrazione V21) e il coseno si calcola nel
  backend: non serve `pgvector`. Un vettore si ricalcola solo se il testo (o il modello) è cambiato. Ogni pressione del pulsante elabora al
  massimo `SEMANTIC_MAX_PER_REFRESH` annunci (200); se ne restano, la pagina lo dice. La lettura della classifica non chiama mai OpenAI.
- Il valore del criterio è la **posizione** dell'annuncio tra i tuoi (percentile del coseno tra gli annunci non scartati), non il coseno: quindi è un
  valore relativo, e con pochi annunci (meno di `SEMANTIC_MIN_REFERENCE`, 10) il criterio resta «non valutabile».
- **Verifica sui tuoi annunci**: confronta salvati o con candidatura con scartati e riporta l'AUC (0,5 = come tirare a sorte) del solo coseno, del
  punteggio attuale e del punteggio con la semantica (peso 3). Con meno di 8 annunci per gruppo la pagina avverte che il dato non è affidabile.
- Costo e quota: le chiamate si registrano come `EMBEDDINGS` nel registro d'uso e contano nel budget mensile (`AI_MONTHLY_BUDGET_USD`), non nella quota
  giornaliera delle richieste di testo. Se revochi il consenso o cancelli i dati del candidato, il vettore del tuo profilo si elimina (quelli degli
  annunci, che sono testo pubblico, restano).
- Risultato della prova dell'autore: su un solo profilo e circa 130 annunci (campione piccolo) l'affinità semantica **non ha separato meglio** salvati e
  scartati del punteggio attuale (AUC 0,57 senza, 0,36 con la semantica); per questo resta spenta di default. Su altri profili può andare diversamente:
  la verifica nella pagina Classifica serve proprio a misurarlo.
- Limiti dichiarati: la spiegazione è meno chiara di quella delle competenze; la resa sull'italiano non è stata misurata oltre a quella prova; non sostituisce il confronto
  di forma ma lo affianca.

### CV e profilo candidato (Fase 3)

- Nel menu **CV e profilo**: carichi un CV in PDF o DOCX (massimo 5 MB), vedi il testo estratto, scarichi il file,
  scegli quale CV è quello corrente e conservi fino a 10 versioni. Lo stesso file caricato due volte non si duplica.
- Il tipo si riconosce dal **contenuto**, non dall'estensione. Si rifiutano: PDF scansionati senza testo, PDF protetti
  da password o con più di 30 pagine, DOCX con macro, file che scompattati superano 40 MB, file che richiedono più di 20 secondi.
  Il DOCX si legge direttamente dall'XML, con un parser che non accetta DTD né entità esterne.
- Il file e il testo estratto sono **cifrati** nel database (AES-256-GCM, legati all'utente e alla riga). La chiave è
  `SETTINGS_ENCRYPTION_KEY`: se la perdi o la cambi, i CV già caricati non si leggono più (vanno ricaricati). Conservala
  insieme ai backup, a parte. Senza quella variabile (solo sviluppo) la chiave deriva da `JWT_SECRET`.
- Il **profilo candidato** lo compili tu; non viene riempito in automatico dal CV. Non è cifrato, perché servirà a filtrare
  e ordinare le offerte.
- **Alias delle competenze** (Fase 6.1): dopo il simbolo `|` si scrivono fino a 6 altri modi in cui una competenza può comparire in un annuncio
  (`Power BI | PowerBI | Microsoft Power BI`). Li usano la classifica e la valutazione del CV; la spiegazione dice quando una competenza è stata
  trovata con un alias. Ai servizi di IA (lettere) si invia solo il nome, mai gli alias.
- **Alias suggeriti** (Fase 7.1): il pulsante «Suggerisci alias» in *CV e profilo* propone varianti note delle tue competenze (una piccola tabella di
  forme equivalenti, come `PowerBI` per `Power BI` o `Postgres` per `PostgreSQL`, e il nome scritto in un'unica parola) **solo se compaiono davvero**
  negli annunci che vedi e fanno trovare la competenza dove oggi non risulta. Ogni proposta mostra quanti annunci in più e un brano d'esempio. Non usa
  l'IA, non invia nulla all'esterno e non modifica il profilo: «Aggiungi» scrive l'alias nel modulo, che vale dopo «Salva il profilo». Il calcolo usa il
  profilo salvato e al massimo `app.ranking.max-ads` annunci recenti. Un alias ambiguo (una sigla breve) può far trovare la competenza dove non c'entra:
  controlla l'esempio.
- Nel log non finiscono mai contenuto né nome dei file. Massimo 10 caricamenti ogni 10 minuti per utente.
- **Eliminazione**: ogni modifica ai CV svuota la cache dell'IA dell'utente; "Elimina tutti i miei dati di candidato"
  cancella anche profilo, lettere e valutazioni. L'account e i robot restano.
- nginx accetta corpi fino a 6 MB solo su `POST /api/candidate/cv`; sul resto delle API il limite resta 1 MB.

### Candidature, colloqui e CV adattato (Fasi 9-15)

**Bacheca Kanban e automazioni (Fasi 9 e 10).** Le candidature hanno sei stati (`APPLIED`, `INTERVIEW_HR`, `INTERVIEW_TECH`, `OFFER`, `REJECTED`, `NO_REPLY`); la colonna «Da candidare» non è uno stato ma deriva dagli annunci salvati. Un controllo periodico (`app.automation.cron`, di partenza ogni 30 minuti) non sposta e non cancella mai nulla: invia il promemoria del colloquio (stato Colloquio con data nelle prossime 24 ore, notifica `INTERVIEW_REMINDER`, email se attiva) e, per le candidature senza novità da più di N giorni (30 di partenza, 0 = spento, regolabile nella pagina Notifiche), una sola notifica riepilogativa `STALLED_APPLICATIONS` con la scheda evidenziata. Sollecito e ringraziamento aprono la pagina Lettere con il tipo già scelto; il testo lo scrive l'IA solo dopo il consenso, nei limiti di quota e budget.

**Banco di domande e allenamento (Fasi 11-13).** Il banco (155 domande: 124 tecniche, 31 di HR, in italiano e inglese, su tre livelli) è un insieme di file curati a mano, letti e validati all'avvio: un file errato (id duplicato, livello fuori da 1-3, testo mancante in una lingua) impedisce l'avvio e indica quale. Non è generato dall'IA. API di lettura per utenti autenticati: `GET /api/interview/topics`, `GET /api/interview/questions` (filtri `lang`, `kind`, `topic`, `level`), `GET/PUT/DELETE /api/interview/progress` (segni «Sapevo» / «Da ripassare» per utente, tabella `interview_progress`), `GET /api/interview/prepare?adId=` (argomenti suggeriti dall'annuncio per parole chiave: un suggerimento basato su parole, non sul significato, e può sbagliare). La pagina `/training/print` produce la versione stampabile (il PDF si ottiene dal browser, non dal server). `POST /api/interview/review` valuta una risposta scritta dall'utente (10-3000 caratteri): al servizio di IA vanno solo domanda, risposta di riferimento e testo dell'utente, mai CV o profilo; il testo non è salvato.

**Simulazione di colloquio (Fase 14).** `POST /api/interview/simulation/start` sceglie dal banco domande per tipo, argomenti, livello e numero (5, 6, 8 o 10); le risposte restano nel browser (`sessionStorage`) e arrivano al portale solo con la richiesta di valutazione, che è **una sola chiamata all'IA** per l'intera simulazione. Media e medie per argomento le calcola il programma (le domande saltate valgono 0, quelle non valutate dal modello non entrano nella media). Si conservano solo i punteggi (ultime 50 simulazioni per utente, eliminabili una per volta), mai il testo delle risposte né i commenti dell'IA.

**CV adattato (Fase 15).** Richiede il consenso all'IA e un CV o un profilo. `POST /api/cv-versions/generate` (campi: `adId` facoltativo, `notes` fino a 500 caratteri, `language` `it` o `en`, `title`; serve almeno l'annuncio o le indicazioni) produce con una sola chiamata un testo in formato semplice (`# nome`, `## sezione`, `- elenco`) e un report con `changes`, `gaps` e `warnings`. Le regole del prompt vietano di inventare fatti; in più il programma segnala in `warnings` i numeri del risultato che non compaiono né nel CV, né nel profilo, né nelle indicazioni. Il nome non viene inviato al servizio di IA. Le versioni (massimo 50 per utente, 20.000 caratteri ciascuna) sono cifrate nel database con un contesto legato all'utente; `GET /api/cv-versions`, `POST` (versione manuale), `GET/PUT/DELETE /api/cv-versions/{id}`, `GET /api/cv-versions/{id}/export?format=docx|pdf`. L'esportazione è prodotta dal backend (DOCX scritto direttamente, PDF con PDFBox con font standard: simboli fuori dall'alfabeto latino possono diventare `?`). Se l'annuncio viene eliminato la versione resta. Migrazione `V26__cv_versions.sql`.

**Interfaccia.** Il menu laterale è raggiungibile a ogni larghezza: sotto i 900 px diventa un pulsante «Menu» (si chiude con Esc, con un clic su una voce o cambiando pagina) e con la finestra bassa scorre.

### Documentazione delle API (Swagger)

- Pagina interattiva: http://localhost:3000/api/docs/ui (anche http://localhost:8080/api/docs/ui)
- Specifica OpenAPI in JSON: `/api/docs`
- Per provare le chiamate protette: `POST /api/auth/login`, copia il `token`, poi **Authorize** (con `Bearer` non serve il valore CSRF).
- In produzione è spenta (`SWAGGER_ENABLED=false`).

### Test

| Dove | Comando | Cosa verifica |
|---|---|---|
| Backend | `scripts/test-backend.sh` (senza Maven installato) oppure `cd backend && mvn test` | regole password, creazione del primo admin, filtro degli annunci, robots.txt, connettori, JWT, blocco dei tentativi; test delle API su un PostgreSQL vero avviato con Testcontainers (login, permessi, primo accesso, recupero password, utenti disattivati, profilo, Swagger, profilo di produzione, cookie di sessione, CSRF, rinnovo a rotazione, consenso/quota/cache dell'IA, CV e profilo: caricamento, duplicati, storico, cifratura, isolamento tra utenti, cancellazione); lettura di PDF e DOCX, anche ostili (zip bomb, macro, entità XML esterne, troppe pagine); lettere (con descrizione completa o estratto) e bozza del profilo con un provider finto (consenso, contenuto inviato e non inviato, cifratura, isolamento tra utenti, annunci cancellati); valutazione del CV (confronto dei termini, leggibilità, citazioni inventate scartate, cifratura, isolamento tra utenti); classifica delle offerte (lettura dello stipendio, calcolo e normalizzazione del punteggio, pesi, ordinamento, filtri, limite di annunci, isolamento tra utenti, nessuna IA); forma della richiesta HTTP verso l'API di Claude su un server locale |
| Frontend | `cd frontend && npm test` | regole della password, sessione su cookie in `apiFetch`: valore CSRF, rinnovo automatico (uno solo per più richieste), sessione scaduta, password temporanea, errori, invio di file; regole sul file del CV e sulle liste del profilo |

I test di integrazione richiedono Docker in esecuzione. Le email non partono: il servizio di invio è simulato.

### Sicurezza

- **Blocco dei tentativi di accesso**: dopo 5 password sbagliate per lo stesso utente in 15 minuti (o 20 dallo
  stesso indirizzo) il login risponde 429 "Troppi tentativi…" fino alla fine della finestra.
  Configurabile con `LOGIN_MAX_PER_USER`, `LOGIN_MAX_PER_IP`, `LOGIN_WINDOW_MINUTES`.
- **nginx**: intestazioni di sicurezza (Content-Security-Policy, X-Frame-Options, nosniff, Referrer-Policy,
  Permissions-Policy), versione nascosta, gzip, cache lunga per i file in `/assets`.
- **Nessuna credenziale nel codice**: il primo amministratore nasce da variabili d'ambiente (vedi "Primo
  amministratore"); `.env` e `.env.prod` sono ignorati da git; a ogni push una scansione (gitleaks) cerca segreti.
- **Profilo di produzione** (`SPRING_PROFILES_ACTIVE=prod`): il backend non parte con il `JWT_SECRET` di
  sviluppo o più corto di 48 caratteri, né senza `SETTINGS_ENCRYPTION_KEY`, né senza un amministratore con una
  `ADMIN_PASSWORD` valida; i messaggi d'errore non mostrano dettagli interni. Per i database creati da versioni
  vecchie (che avevano utenti iniziali con password note) l'admin con quella password deve cambiarla al primo
  accesso e l'utente `mario` viene disattivato.
- **Porte**: in sviluppo e in produzione sono pubblicate solo su `127.0.0.1`; in produzione database e backend
  non sono raggiungibili dall'esterno.
- **Segnalare una vulnerabilità**: vedi [SECURITY.md](SECURITY.md).
- Dipendenze: `npm audit` senza vulnerabilità; Dependabot propone gli aggiornamenti ogni settimana.

### Integrazione continua

`.github/workflows/ci.yml` (GitHub Actions), a ogni push su `main` e a ogni pull request:
test e build del backend (`mvn verify`, con Testcontainers), `npm audit`, test e build del frontend,
build delle due immagini Docker. Si attiva quando il progetto viene pubblicato su un repository GitHub.

### Messa in produzione

```bash
cp .env.prod.example .env.prod      # compila password, segreti e PUBLIC_URL
docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build
```

- Database e backend non sono esposti: si entra solo dal frontend (nginx) su `FRONTEND_PORT`, pubblicata su
  `FRONTEND_BIND` (default `127.0.0.1`: ci pensa il reverse proxy HTTPS).
- Niente Mailpit: configura l'SMTP vero in **Impostazioni → Email / SMTP** e prova con "Invia email di prova".
- HTTPS: metti davanti un reverse proxy (Caddy, Traefik o nginx) con il certificato, che inoltra a `FRONTEND_PORT`.
- Primo accesso: l'utente è `ADMIN_USERNAME` con la password di `ADMIN_PASSWORD` (obbligatoria al primo avvio);
  il portale chiede subito di sceglierne una nuova. Poi togli `ADMIN_PASSWORD` da `.env.prod`.
- Riavvio automatico dei container e controllo di salute del backend (`/actuator/health`).
- Backup del database: `scripts/backup-db.sh docker-compose.prod.yml .env.prod` (crea `backups/jobfinder-AAAAMMGG-HHMM.sql.gz`;
  il comando di ripristino è scritto in testa allo script). Lo script verifica che il dump sia completo, tiene le
  copie degli ultimi `KEEP_DAYS` giorni (default 14) e le rende leggibili solo da te. Le chiavi API e la password
  SMTP sono nel backup in forma cifrata: conserva a parte `SETTINGS_ENCRYPTION_KEY`, senza la quale non si leggono.

## Sviluppo locale (senza ricostruire le immagini)

```bash
docker compose up -d db                     # solo il database
cd backend && mvn spring-boot:run           # backend su :8080 (usa il DB su :5434)
cd frontend && npm install && npm run dev   # frontend su :5173 con proxy verso :8080
```

## Struttura

```
backend/   Spring Boot (auth/, security/, user/, config/, common/, geo/, source/, robot/, engine/, ads/, settings/), migration Flyway in resources/db/migration
frontend/  React (pages/, components/AppLayout, context/AuthContext, api/client.js, labels.js)
scripts/   test del backend senza Maven, backup del database
.github/   CI (GitHub Actions) e Dependabot
docker-compose.yml        sviluppo (con Mailpit)
docker-compose.prod.yml   produzione (vedi "Messa in produzione")
```

## Uso responsabile delle fonti

Il portale legge annunci da API pubbliche (Remotive, Arbeitnow, Adzuna, Jooble) e, su richiesta, da pagine web.
Per le pagine web monitorate controlla il `robots.txt` prima di ogni pagina e rispetta un intervallo minimo tra le richieste.
Le fonti Subito.it e LinkedIn non applicano questo controllo: il loro `robots.txt` vieta l'accesso automatico senza permesso,
quindi sono spente di default, con intervalli di 5 secondi e una cache. Se le accendi, la responsabilità è tua e nel rispetto
dei termini d'uso dei siti. Il programma non aggira blocchi, limiti o controlli anti-bot.

## Diritti

Parti originali © 2026 Pietro Cammise; base didattica fornita nel corso (vedi «Origine e contributi» nel README). Il repository non
ha una licenza d'uso, scelta voluta: senza licenza il codice non può essere riutilizzato, modificato o ridistribuito senza il
permesso dell'autore. Vale anche per il materiale in `screenshots/` e `site/`.
