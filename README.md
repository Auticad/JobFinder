# JobFinder

Portale personale per cercare lavoro: raccoglie gli annunci da più fonti, li ordina in base al **tuo** profilo spiegando ogni punteggio, e ti aiuta a preparare CV e lettere. Backend Java/Spring Boot, frontend React, database PostgreSQL, tutto in Docker.

> **Sintesi.** Imposti uno o più *robot di ricerca*; il portale scarica gli annunci, toglie i doppioni e li ordina con un punteggio da 0 a 100 che mostra, criterio per criterio, da cosa deriva. Il CV resta cifrato nel database. Le funzioni con intelligenza artificiale sono **facoltative, spente di default** e partono solo dopo un tuo consenso esplicito. Il resto funziona per intero senza IA e senza inviare nulla a servizi esterni.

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

### 6. Robot, candidature e panoramica

I robot cercano per parole chiave e zona su più fonti, anche automaticamente; ogni esecuzione è registrata. Gli annunci si salvano, si scartano e si seguono come candidature (con stato e note). La panoramica riassume l'attività.

| Robot | Candidature |
|---|---|
| ![Robot di ricerca](screenshots/robot.png) | ![Candidature per stato](screenshots/candidature.png) |

![Panoramica](screenshots/panoramica.png)

---

## Fonti degli annunci

Remotive e Arbeitnow (senza chiave), Adzuna e Jooble (chiavi API gratuite, da inserire nelle Impostazioni), pagine web da monitorare e, **spente di default**, Subito.it e LinkedIn. Il portale rispetta `robots.txt`, i limiti di richieste e i termini d'uso di ogni fonte e non aggira blocchi o controlli anti-bot; se accendi le fonti che li vietano, la responsabilità è tua. Dettagli in [DOCUMENTAZIONE.md](DOCUMENTAZIONE.md).

## Che cosa lascia il portale (e quando)

| Funzione | Invia qualcosa all'esterno? |
|---|---|
| Robot di ricerca | Sì, la ricerca verso le fonti scelte (parole chiave e zona) |
| Classifica, alias suggeriti, leggibilità del CV, confronto dei requisiti | No: tutto si calcola nel backend |
| Bozza del profilo, lettere, requisiti dell'annuncio | Solo con consenso e con provider scelto (Claude o OpenAI). Il nome non parte; alla valutazione va solo il testo dell'annuncio |
| Affinità semantica (facoltativa, peso 0 di partenza) | Solo con consenso proprio e solo premendo «Calcola le affinità» |

Quota giornaliera per utente, budget mensile complessivo e registro dei costi limitano la spesa. Le chiavi API stanno solo nelle variabili d'ambiente (`.env`), mai nel codice.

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

Il progetto è nato per fasi (robot e fonti, CV e profilo, lettere, valutazione, classifica, affinità semantica, alias suggeriti); ogni fase ha test automatici e la suite completa del backend conta oltre 300 test.

## Diritti

**Tutti i diritti riservati.** Il repository non ha una licenza d'uso: senza licenza il codice, i testi e le immagini non possono essere riutilizzati, modificati o ridistribuiti senza il permesso scritto dell'autore.

Una nota onesta: se il repository è pubblico, chiunque può leggerlo, e le condizioni di GitHub consentono di visualizzarlo e di crearne un fork all'interno della piattaforma. **Nessuna scelta tecnica impedisce a qualcuno di copiare ciò che è pubblico**: l'unica protezione è quella giuridica del diritto d'autore. Se vuoi un contatto per un permesso, scrivi all'autore tramite il suo profilo [Auticad](https://github.com/Auticad).
