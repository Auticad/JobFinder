# JobFinder

Portale personale per cercare lavoro: raccoglie gli annunci da più fonti, li ordina in base al **tuo** profilo spiegando ogni punteggio, e ti aiuta a seguire le candidature, adattare il CV, scrivere lettere e prepararti ai colloqui. Backend Java/Spring Boot, frontend React, database PostgreSQL, tutto in Docker.

> **Sintesi.** Imposti uno o più *robot di ricerca*; il portale scarica gli annunci, toglie i doppioni e li ordina con un punteggio da 0 a 100 che mostra, criterio per criterio, da cosa deriva. Il CV resta cifrato nel database. Le funzioni con intelligenza artificiale sono **facoltative, spente di default** e partono solo dopo un tuo consenso esplicito. Il resto (classifica, bacheca delle candidature, banco di domande per i colloqui, versione stampabile) funziona per intero senza IA e senza inviare nulla a servizi esterni.

Le schermate qui sotto sono state scattate su una copia dimostrativa con **dati interamente inventati** (annunci, aziende, profilo «Anna Esempio») e con un servizio di IA simulato: i testi di lettera e valutazione sono esempi, non l'output di un modello vero.

Sito di presentazione: <https://auticad.github.io/JobFinder/> · Riferimento tecnico: [DOCUMENTAZIONE.md](DOCUMENTAZIONE.md) · Sicurezza: [SECURITY.md](SECURITY.md)

---

## Che cosa fa

### 1. Annunci ordinati per te, con la spiegazione

Ogni annuncio riceve un punteggio da 0 a 100 calcolato dal programma (non da un'IA) su sette criteri: competenze, ruolo, zona, lavoro da remoto, contratto, stipendio e freschezza. Aprendo «Da cosa deriva il punteggio» vedi per ogni criterio il peso, i punti e ciò che è stato trovato. Un criterio che non si può valutare (dato mancante) **non conta né a favore né contro** e viene indicato come tale.

![Elenco annunci ordinato per punteggio personale, con la spiegazione del primo](screenshots/annunci-classifica.png)

### 2. Tu decidi quanto pesa ogni criterio

Nella pagina *Classifica* scegli da 0 (escluso) a 5 l'importanza di ogni criterio, i contratti graditi e lo stipendio minimo. Il punteggio non viene salvato: si ricalcola a ogni richiesta, quindi non resta mai indietro rispetto a profilo e pesi.

![Pagina Classifica: criteri e pesi](screenshots/criteri-e-pesi.png)

### 3. Profilo, CV e alias delle competenze

Carichi il CV (PDF o DOCX, max 5 MB): il file è cifrato nel database e il tipo è riconosciuto dal contenuto. Il profilo lo compili tu. Per ogni competenza puoi indicare **alias** (`Power BI | PowerBI`), cioè altri modi in cui può comparire in un annuncio. Il pulsante **Suggerisci alias** li cerca per te negli annunci che vedi, senza IA: propone una variante solo se compare davvero e fa trovare la competenza dove oggi non risulta, con un brano d'esempio. Non modifica nulla finché non premi «Salva il profilo».

![CV e profilo con gli alias suggeriti](screenshots/alias-suggeriti.png)

### 4. Lettere di presentazione (IA, facoltativa)

Una bozza scritta a partire dall'annuncio (descrizione completa, se la fonte la fornisce), dal CV e dal profilo. Il tuo nome non viene inviato al servizio di IA; la lettera è cifrata nel database e si può modificare, copiare, scaricare e rigenerare. Resta una bozza da rileggere: le regole del prompt vietano di inventare fatti, ma l'IA può sbagliare.

![Lettera di presentazione](screenshots/lettere.png)

### 5. Valutazione del CV rispetto a un annuncio

**Non è un punteggio ATS**: nessuno conosce l'algoritmo dei singoli ATS. L'IA, che riceve solo il testo dell'annuncio, ne elenca i requisiti con la frase da cui nascono (scartati se la frase non compare davvero). Il confronto con il CV lo fa il programma, a parole intere, e per ogni requisito mostra la prova: «Nel CV», «Solo nel profilo» o «Non trovato». In più, controlli di leggibilità del file (testo estraibile, sezioni, date, recapiti).

![Valutazione del CV rispetto a un annuncio](screenshots/valutazione-cv.png)

### 6. Candidature su una bacheca Kanban

Le candidature sono una bacheca a sette colonne: *Da candidare* (gli annunci che hai salvato), *Candidato*, *Colloquio HR*, *Colloquio tecnico*, *Offerta*, *Rifiutato*, *Nessuna risposta*. Sposti le schede trascinandole oppure dal menu a tendina in fondo alla scheda (utile da tastiera); un clic sulla scheda apre l'annuncio. Le automazioni sono volutamente prudenti: **non spostano e non cancellano mai nulla**, avvisano e lasciano decidere a te. Promemoria del colloquio nelle 24 ore precedenti, avviso sulle candidature ferme da troppo tempo (soglia regolabile) con la risposta «Ancora in corso» o «Nessuna risposta», pulsanti per scrivere un sollecito o un ringraziamento con l'IA (solo con il tuo consenso; la firma resta un segnaposto).

![Bacheca Kanban delle candidature](screenshots/candidature.png)

### 7. CV adattato a un annuncio (IA facoltativa)

Dal dettaglio di un annuncio, «Adatta il CV», oppure dalla pagina *CV adattati* con tue indicazioni libere. L'IA riordina e riformula **solo ciò che c'è già** nel CV e nel profilo: le regole del prompt le vietano di aggiungere fatti. Poiché questo non basta, il programma controlla il risultato: se compaiono numeri (anni, percentuali, quantità) che non sono né nel CV, né nel profilo, né nelle tue indicazioni, la versione è segnalata «Da controllare». Ogni versione si salva (cifrata), si modifica a mano e si scarica in **DOCX** e **PDF**; un report elenca che cosa è stato cambiato e quali requisiti dell'annuncio il CV non copre. Il tuo nome non viene inviato al servizio di IA.

![CV adattato: testo, report e avvisi](screenshots/cv-adattato.png)

### 8. Allenamento ai colloqui, versione stampabile e simulazione

Un banco di **155 domande curate a mano** (124 tecniche e 31 di colloquio HR) in italiano e inglese, su tre livelli, con risposte brevi come a un colloquio. Argomenti: Java, JavaScript, React, Spring Boot, API REST, scambio dati tra database e applicazione, Docker, Spring AI, RAG, embedding. Nella pagina *Allenamento* la risposta resta nascosta finché non la chiedi; poi segni «Sapevo» o «Da ripassare» e il progresso resta salvato per utente. Una pagina di **stampa** (A4, anche in PDF dal browser) produce l'elenco con le soluzioni in fondo, con le risposte o con righe vuote per scrivere. Le domande sono nel banco, non le inventa l'IA.

Due funzioni con IA, facoltative: sotto ogni domanda puoi scrivere la tua risposta e farla valutare (al servizio vanno solo domanda, risposta di riferimento e il tuo testo, mai CV o profilo; il testo non è salvato); nella *Simulazione di colloquio* le domande arrivano una alla volta, senza tornare indietro, con timer facoltativo, e **una sola richiesta** valuta tutte le risposte. Media e medie per argomento le calcola il programma; si conservano solo i punteggi, mai il testo.

![Allenamento ai colloqui](screenshots/allenamento.png)

![Risultato di una simulazione di colloquio](screenshots/simulazione-risultato.png)

### 9. Robot, panoramica e uso da telefono

I robot cercano per parole chiave e zona su più fonti, anche automaticamente; ogni esecuzione è registrata. La panoramica riassume l'attività. Il menu laterale è raggiungibile a ogni larghezza: su schermi stretti diventa un pulsante «Menu» che si apre e si chiude da solo, e con la finestra bassa scorre invece di tagliare le voci.

| Robot | Menu su telefono |
|---|---|
| ![Robot di ricerca](screenshots/robot.png) | ![Menu aperto su uno schermo stretto](screenshots/menu-mobile.png) |

![Panoramica](screenshots/panoramica.png)

---

## Fonti degli annunci

Remotive e Arbeitnow (senza chiave), Adzuna e Jooble (chiavi API gratuite, da inserire nelle Impostazioni), pagine web da monitorare e, **spente di default**, Subito.it e LinkedIn. Il portale non aggira blocchi o controlli anti-bot. Regole e limiti di ogni fonte sono descritti in [Uso responsabile e limiti](#uso-responsabile-e-limiti); altri dettagli in [DOCUMENTAZIONE.md](DOCUMENTAZIONE.md).

## Che cosa lascia il portale (e quando)

| Funzione | Invia qualcosa all'esterno? |
|---|---|
| Robot di ricerca | Sì, la ricerca verso le fonti scelte (parole chiave e zona) |
| Classifica, alias suggeriti, leggibilità del CV, confronto dei requisiti | No: tutto si calcola nel backend |
| Bozza del profilo, lettere, CV adattato, requisiti dell'annuncio | Solo con consenso e con provider scelto (Claude o OpenAI). Il nome non parte; alla valutazione del CV va solo il testo dell'annuncio |
| Valutazione delle risposte e simulazione di colloquio | Solo con consenso: partono domanda, risposta di riferimento e il testo che scrivi, mai CV o profilo |
| Banco di domande, allenamento, pagina stampabile, bacheca | No: tutto resta nel portale |
| Affinità semantica (facoltativa, peso 0 di partenza) | Solo con consenso proprio e solo premendo «Calcola le affinità» |

Quota giornaliera per utente, budget mensile complessivo e registro dei costi limitano la spesa. Le chiavi API stanno solo nelle variabili d'ambiente (`.env`), mai nel codice.

## Uso responsabile e limiti

- I dati raccolti restano sul computer di chi usa il portale: nel repository ci sono solo gli schemi SQL, nessun dato.
- Per le pagine web che l'utente sceglie di monitorare, il portale legge `robots.txt` prima di ogni pagina (anche dopo un reindirizzamento) e attende almeno 2 secondi tra due richieste allo stesso sito.
- Le fonti **Subito.it** e **LinkedIn** non applicano questo controllo: sono **spente di default**, usano intervalli lunghi (5 secondi tra due richieste) e una cache. Il `robots.txt` di entrambi vieta l'accesso automatico senza permesso, e i loro termini d'uso possono vietarlo: se le accendi, la responsabilità è tua.
- Le fonti con API pubblica (Remotive, Arbeitnow, Adzuna, Jooble) si usano secondo le condizioni dei rispettivi servizi.

## Limiti dichiarati

- Il punteggio è uno strumento per **ordinare**, non un giudizio: non dice quanto un lavoro sia buono né quante probabilità hai di essere scelto. Il confronto è di forma (parole intere): un sinonimo non scritto nel profilo, nemmeno come alias, non si riconosce.
- La descrizione completa dell'annuncio dipende dalla fonte: alcune danno il testo intero, altre solo un'anteprima.
- L'**affinità semantica** è stata misurata dall'autore su un solo profilo e circa 130 annunci (campione piccolo): non ha separato meglio gli annunci salvati da quelli scartati del punteggio già disponibile, per questo resta spenta. Su altri profili può andare diversamente; la pagina Classifica contiene la verifica per misurarlo sui propri dati.
- Il frontend e il backend sono pensati per un uso personale o di un piccolo gruppo, non come servizio pubblico.

## Avvio rapido

Servono Docker e Docker Compose.

```bash
cp .env.example .env        # poi modifica password e JWT_SECRET
docker compose up -d --build
```

Apri <http://localhost:3000>. Le porte sono pubblicate solo su `127.0.0.1`. Nel codice non ci sono utenti né password predefinite: al primo avvio il backend crea l'amministratore con le variabili `ADMIN_*` del file `.env` (in sviluppo, se la password è vuota ne genera una casuale e la scrive una sola volta nel log). Non c'è registrazione pubblica: gli utenti li crea l'amministratore.

Messa in produzione, configurazione delle fonti e dell'IA, API e backup: [DOCUMENTAZIONE.md](DOCUMENTAZIONE.md).

## Tecnologie

| Strato | Tecnologia |
|---|---|
| Frontend | React 19 + Vite, servito da nginx |
| Backend | Java 21, Spring Boot 4, Spring Security (sessione in cookie HttpOnly, CSRF), Flyway |
| Database | PostgreSQL 16 |
| Test | JUnit e Testcontainers (PostgreSQL vero) per il backend, Vitest per il frontend; integrazione continua con GitHub Actions e controllo dei segreti |

Il progetto è nato per fasi (robot e fonti, CV e profilo, lettere, valutazione, classifica, affinità semantica, alias suggeriti, bacheca delle candidature, banco di domande e allenamento, simulazione di colloquio, CV adattato); ogni fase ha test automatici e la suite completa del backend conta oltre 400 test, più 120 test del frontend.

## Origine e contributi

Il progetto è partito da una base didattica fornita dal docente nel corso: la creazione dell'applicazione e la parte di accesso e sicurezza. Ho poi modificato queste parti per renderle più sicure (ad esempio con la sessione su cookie HttpOnly). Tutto il resto è opera mia (fasi F0-F15): robot e fonti, profilo e CV, lettere, valutazione del CV, classifica con punteggio spiegato, affinità semantica, alias suggeriti, bacheca delle candidature, banco di domande e allenamento, simulazione di colloquio, CV adattato, oltre ai test automatici.

## Diritti

**Parti originali © 2026 Pietro Cammise; base didattica fornita nel corso.** Il repository non ha una licenza d'uso, ed è una scelta voluta: senza licenza il codice, i testi e le immagini non possono essere riutilizzati, modificati o ridistribuiti senza il permesso scritto dell'autore. La base didattica descritta in «Origine e contributi» non è coperta da questa dichiarazione.

Una nota onesta: se il repository è pubblico, chiunque può leggerlo, e le condizioni di GitHub consentono di visualizzarlo e di crearne un fork all'interno della piattaforma. **Nessuna scelta tecnica impedisce a qualcuno di copiare ciò che è pubblico**: l'unica protezione è quella giuridica del diritto d'autore. Se vuoi un contatto per un permesso, scrivi all'autore tramite il suo profilo [Auticad](https://github.com/Auticad).
