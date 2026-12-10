# Sicurezza

## Segnalare una vulnerabilità

Non aprire una issue pubblica. Usa la segnalazione privata di GitHub: scheda **Security → Report a vulnerability**
di questo repository. Descrivi cosa hai trovato, come riprodurlo e l'impatto che immagini. Rispondo appena possibile;
è un progetto personale, quindi non ci sono tempi garantiti.

## Cosa è coperto

Ultima versione sul ramo `main`. Non ci sono rami di manutenzione.

## Come è pensata la sicurezza

- Nessuna credenziale nel codice: il primo amministratore nasce da `ADMIN_PASSWORD` (vedi [DOCUMENTAZIONE.md](DOCUMENTAZIONE.md)).
- Password salvate con BCrypt; chiavi API e password SMTP cifrate con AES-256-GCM (`SETTINGS_ENCRYPTION_KEY`).
- Sessione in cookie HttpOnly (`SameSite=Lax`, `Secure` in produzione) con token di rinnovo a rotazione e rilevamento del riuso; protezione CSRF a doppio invio; nessun token in `localStorage`.
- Blocco dei tentativi di accesso ripetuti; sessioni chiuse al cambio password, al reset e alla disattivazione.
- CV cifrati nel database (AES-256-GCM, legati all'utente e alla riga: una riga copiata su un altro utente non si decifra); tipo riconosciuto dal contenuto; limiti su dimensione, pagine, dimensione scompattata e tempo di lettura; DOCX con macro rifiutati; XML senza DTD né entità esterne; mai contenuto o nomi di file nel log.
- Funzioni con IA spente di default; con un provider esterno (Anthropic o OpenAI, la chiave solo da variabile d'ambiente) servono il consenso dell'utente (separato per provider), una quota giornaliera e un budget mensile; i testi di annunci e CV sono trattati come dati non fidati. Alla lettera si inviano l'annuncio (descrizione completa fino a 6.000 caratteri, se disponibile), il testo del CV e il profilo, senza nome né preferenze. Lettere cifrate nel database (legate a utente e lettera); il nome dell'utente non viene inviato al servizio di IA; la risposta dell'IA è solo testo e non comanda azioni; la bozza del profilo non viene salvata senza conferma. Per la valutazione del CV al servizio di IA va solo il testo dell'annuncio (mai CV né profilo); i requisiti proposti dall'IA entrano nel risultato solo se la loro citazione compare nell'annuncio; il risultato è cifrato nel database. La classifica delle offerte (punteggio personale) non usa l'IA e non invia nulla all'esterno: si calcola nel backend da profilo, pesi e testo dell'annuncio; i pesi stanno in chiaro nel database e si cancellano con i dati del candidato. Gli alias delle competenze restano nel portale: all'IA si invia solo il nome della competenza. Gli alias suggeriti si calcolano nel backend, senza IA e senza inviare nulla all'esterno. Alla valutazione del CV si invia il testo dell'annuncio (descrizione completa fino a 8.000 caratteri, se disponibile), mai il CV né il profilo. L'affinità semantica (facoltativa, peso 0 di partenza) invia a OpenAI, solo con un consenso proprio e solo dal pulsante «Calcola le affinità», titolo, ruoli, nomi delle competenze e riepilogo del profilo e titolo e descrizione (fino a 3.000 caratteri) degli annunci: mai CV, esperienze, nome, email né alias; i vettori stanno nel database, quello del profilo si elimina con la revoca del consenso e con i dati del candidato; la lettura della classifica non chiama mai il servizio.
- In produzione (`SPRING_PROFILES_ACTIVE=prod`) il backend rifiuta segreti deboli o assenti.
- Le porte sono pubblicate solo su `127.0.0.1`; in produzione serve un reverse proxy con HTTPS.

## Se pubblichi o gestisci un'istanza

- Genera segreti casuali (`openssl rand -base64 48` per `JWT_SECRET`, `-base64 32` per `SETTINGS_ENCRYPTION_KEY`).
- Non versionare mai `.env` e `.env.prod`; togli `ADMIN_PASSWORD` dopo il primo avvio.
- Se un segreto finisce per errore in un commit, consideralo compromesso: cambialo, non basta cancellare il file.
- Fai backup (`scripts/backup-db.sh`) e conserva a parte `SETTINGS_ENCRYPTION_KEY`: senza, anche i CV cifrati non si leggono più.
