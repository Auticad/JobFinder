import { useEffect, useState } from 'react';
import { semanticApi } from '../api/client.js';
import { aucVerdict, formatAuc, formatCost, roundsLeft, semanticProgress } from '../rankUtils.js';

/**
 * Affinità semantica (Fase 7, facoltativa): consenso all'invio dei testi a OpenAI, calcolo dei vettori su richiesta,
 * verifica sui propri dati. Nulla parte senza un clic dell'utente.
 */
export default function SemanticPanel({ onChanged }) {
  const [status, setStatus] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState('');
  const [last, setLast] = useState(null);
  const [check, setCheck] = useState(null);

  useEffect(() => {
    semanticApi.status().then(setStatus).catch((e) => setError(e.message));
  }, []);

  async function run(label, fn) {
    setError('');
    setBusy(label);
    try {
      await fn();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy('');
    }
  }

  const toggleConsent = (granted) =>
    run('consent', async () => {
      setStatus(await semanticApi.consent(granted));
      if (!granted) {
        setLast(null);
        setCheck(null);
      }
      onChanged?.();
    });

  const refresh = () =>
    run('refresh', async () => {
      const r = await semanticApi.refresh();
      setLast(r);
      setStatus(await semanticApi.status());
      setCheck(null);
      onChanged?.();
    });

  const verify = () => run('check', async () => setCheck(await semanticApi.check()));

  if (!status) {
    return (
      <section className="card" aria-labelledby="sem-title">
        <h2 id="sem-title">Affinità semantica (facoltativa)</h2>
        {error ? <div className="alert" role="alert">{error}</div> : <p className="muted">Caricamento…</p>}
      </section>
    );
  }

  const rounds = roundsLeft(status.adsPending, status.maxPerRefresh);

  return (
    <section className="card stack-form" aria-labelledby="sem-title">
      <h2 id="sem-title">Affinità semantica (facoltativa)</h2>
      <p className="small muted">
        Confronta il significato del testo di ogni annuncio con il tuo profilo, anche quando le parole sono diverse (esempio: «sviluppo di
        servizi» e «backend»). Per farlo i testi vengono trasformati in numeri (vettori) da un servizio di OpenAI
        ({status.model}). È un criterio in più: parte escluso (peso 0) e lo attivi tu dalla tabella dei pesi.
      </p>

      {error && <div className="alert" role="alert">{error}</div>}
      {!status.available && (
        <div className="notice" role="status">Non disponibile: {status.unavailableReason}.</div>
      )}

      <div className="notice small">
        <strong>Che cosa parte verso OpenAI, solo se acconsenti e premi «Calcola»:</strong>
        <ul className="plain-list">
          <li>del tuo profilo: titolo professionale, ruoli desiderati, nomi delle competenze (non gli alias) e riepilogo;</li>
          <li>di ogni annuncio: titolo e primi 3.000 caratteri della descrizione (testo già pubblico, senza azienda né sede);</li>
          <li>non partono: CV, esperienze, nome, email, zone, stipendio.</li>
        </ul>
        I vettori restano nel tuo database. Se revochi il consenso o cancelli i dati del candidato, il vettore del tuo profilo si elimina.
      </div>

      <label className="checkbox">
        <input
          type="checkbox"
          checked={status.consentGranted}
          disabled={busy !== '' || !status.available}
          onChange={(e) => toggleConsent(e.target.checked)}
        />{' '}
        Acconsento all'invio a OpenAI dei testi indicati sopra per calcolare l'affinità semantica
      </label>

      {status.consentGranted && (
        <>
          <p className="small">
            {status.profileReady ? 'Il vettore del tuo profilo è aggiornato.' : 'Il vettore del tuo profilo non è ancora calcolato.'}{' '}
            {semanticProgress(status)}
            {rounds > 1 && ` Ogni calcolo ne elabora al massimo ${status.maxPerRefresh}: servono circa ${rounds} calcoli.`}
          </p>
          <div className="actions">
            <button
              type="button"
              className="primary"
              disabled={busy !== '' || !status.available || (status.profileReady && status.adsPending === 0)}
              onClick={refresh}
            >
              {busy === 'refresh' ? 'Calcolo in corso…' : 'Calcola le affinità'}
            </button>
            <button type="button" className="secondary" disabled={busy !== '' || !status.profileReady} onClick={verify}>
              {busy === 'check' ? 'Verifica…' : 'Verifica sui miei annunci'}
            </button>
          </div>
        </>
      )}

      {last && (
        <p className="small" role="status">
          Calcolati {last.embeddedAds} annunci{last.profileEmbedded ? ' e il profilo' : ''}; token usati: {last.tokens}; costo stimato:{' '}
          {formatCost(last.costUsd)}.{last.remaining > 0 ? ` Ne restano ${last.remaining}: premi di nuovo «Calcola».` : ''}
        </p>
      )}

      {check && <CheckResult check={check} />}

      <p className="small muted">
        Limiti da conoscere: il valore è la posizione dell'annuncio tra i tuoi (relativa, non assoluta), quindi con annunci tutti simili
        distingue comunque; la spiegazione è meno chiara di quella delle competenze; la resa sull'italiano non è garantita. Il costo di
        questo modello è di circa 0,02 $ per milione di token (qualche centesimo per mille annunci).
      </p>
    </section>
  );
}

function CheckResult({ check }) {
  return (
    <div className="card inner">
      <h3>Verifica sui tuoi annunci</h3>
      <p className="small">
        Annunci salvati o con candidatura: {check.positives}. Annunci scartati: {check.negatives}.
      </p>
      {check.measures.length > 0 && (
        <table className="small">
          <thead>
            <tr>
              <th scope="col">Criterio</th>
              <th scope="col">AUC</th>
              <th scope="col">Lettura</th>
            </tr>
          </thead>
          <tbody>
            {check.measures.map((m) => (
              <tr key={m.id}>
                <td>{m.label}</td>
                <td>{formatAuc(m.auc)}</td>
                <td>{aucVerdict(m.auc)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {!check.enough && (
        <div className="notice small" role="status">Pochi dati: i numeri sopra non sono affidabili.</div>
      )}
      <ul className="plain-list small muted">
        <li>AUC: probabilità che un annuncio salvato prenda un valore più alto di uno scartato. 0,50 = come tirare a sorte, 1 = separazione perfetta.</li>
        {check.notes.map((n) => (
          <li key={n}>{n}</li>
        ))}
      </ul>
    </div>
  );
}
