import { useCallback, useEffect, useState } from 'react';
import { aiApi } from '../api/client.js';
import { aiBlockedReason } from '../aiUtils.js';

const PROVIDER_NAMES = { claude: 'Claude, di Anthropic', openai: 'OpenAI' };

/** Legge lo stato delle funzioni con IA e permette di aggiornarlo dopo ogni uso (la quota cambia). */
export function useAiStatus() {
  const [status, setStatus] = useState(null);
  const [error, setError] = useState(null);

  const refresh = useCallback(async () => {
    try {
      setStatus(await aiApi.status());
      setError(null);
    } catch (e) {
      setError(e.message);
    }
  }, []);

  useEffect(() => {
    refresh();
  }, [refresh]);

  return { status, error, refresh, setStatus };
}

/**
 * Riquadro di stato: se le funzioni sono spente lo dice, altrimenti chiede il consenso (con l'informativa)
 * e, una volta dato, mostra l'uso di oggi e permette di revocarlo.
 */
export default function AiNotice({ status, error, onChange }) {
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState(null);

  async function setConsent(granted) {
    setBusy(true);
    setErr(null);
    try {
      onChange(await aiApi.setConsent(granted));
    } catch (e) {
      setErr(e.message);
    } finally {
      setBusy(false);
    }
  }

  if (error) return <div className="alert" role="alert">{error}</div>;
  if (!status) return <p className="muted small">Verifica dello stato dell'IA…</p>;

  if (!status.available) {
    return (
      <div className="ai-box ai-off" role="status">
        <strong>Funzioni con IA non attive.</strong> {aiBlockedReason(status)}.
        <span className="muted small"> Il resto del portale funziona normalmente.</span>
      </div>
    );
  }

  if (status.consentRequired && !status.consentGranted) {
    return (
      <div className="ai-box ai-consent">
        <h3>Consenso all'uso dell'IA</h3>
        {err && <div className="alert" role="alert">{err}</div>}
        <p className="small">
          Per generare il testo, il portale invia al servizio di IA ({PROVIDER_NAMES[status.provider] || status.provider}) il
          contenuto dell'annuncio, del tuo CV corrente e del tuo profilo. <strong>Il CV può contenere nome e recapiti</strong>, e verrebbero inviati
          anch'essi. Il portale non invia altro. Come il servizio tratta i dati dipende dalle sue condizioni, non dal portale.
        </p>
        <p className="small muted">
          Puoi revocare il consenso quando vuoi: le risposte tenute in cache dal portale vengono cancellate. Ogni utente ha una quota giornaliera
          ({status.dailyLimit} richieste) e il portale ha un budget mensile.
        </p>
        <button className="primary small" disabled={busy} onClick={() => setConsent(true)}>
          {busy ? 'Salvataggio…' : 'Acconsento all\'invio del testo'}
        </button>
      </div>
    );
  }

  const blocked = aiBlockedReason(status);
  return (
    <div className={`ai-box ${blocked ? 'ai-warn' : 'ai-on'}`} role="status">
      {err && <div className="alert" role="alert">{err}</div>}
      {blocked ? <strong>{blocked}.</strong> : <span>Funzioni con IA attive.</span>}{' '}
      <span className="muted small">
        Oggi hai usato {status.dailyUsed} richieste su {status.dailyLimit}.
      </span>
      {status.consentRequired && (
        <button className="secondary small ai-revoke" disabled={busy} onClick={() => setConsent(false)}>
          Revoca il consenso
        </button>
      )}
    </div>
  );
}
