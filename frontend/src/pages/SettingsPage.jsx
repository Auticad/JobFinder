import { useEffect, useState } from 'react';
import { Navigate } from 'react-router-dom';
import { adminApi } from '../api/client.js';
import { useAuth } from '../context/AuthContext.jsx';

/** Istruzioni brevi per ottenere le chiavi delle fonti che le richiedono. */
const KEY_HELP = {
  ADZUNA: (
    <>
      Registrati su <a href="https://developer.adzuna.com/signup" target="_blank" rel="noreferrer">developer.adzuna.com</a>:
      App ID e App Key sono nel tuo account e arrivano subito.
    </>
  ),
  JOOBLE: (
    <>
      Chiedi la chiave su <a href="https://it.jooble.org/api/about" target="_blank" rel="noreferrer">it.jooble.org/api/about</a>{' '}
      (deve essere il dominio italiano): arriva per email.
    </>
  ),
};

export default function SettingsPage() {
  const { user } = useAuth();
  const [data, setData] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    if (user.role !== 'ADMIN') return;
    adminApi.settings().then(setData).catch((e) => setError(e.message));
  }, [user.role]);

  if (user.role !== 'ADMIN') return <Navigate to="/" replace />;

  const replaceSource = (updated) =>
    setData((d) => ({ ...d, sources: d.sources.map((s) => (s.code === updated.code ? updated : s)) }));

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Impostazioni</h1>
          <p className="muted">Fonti degli annunci, chiavi API, esecuzioni automatiche e pulizia. Visibili solo all'amministratore.</p>
        </div>
      </header>

      {error && <div className="alert">{error}</div>}
      {!data && !error && <p className="muted">Caricamento…</p>}

      {data && (
        <>
          <h2 className="section-title">Fonti</h2>
          <p className="muted small">
            Una fonte spenta sparisce dal modulo dei robot e viene saltata anche dai robot che l'avevano scelta.
            Le chiavi sono salvate cifrate: qui se ne vedono solo le ultime 4 cifre.
          </p>
          <div className="settings-grid">
            {data.sources.map((s) => (
              <SourceCard key={s.code} source={s} onSaved={replaceSource} />
            ))}
          </div>

          <h2 className="section-title">Email / SMTP</h2>
          <SmtpCard />

          <h2 className="section-title">Esecuzioni e pulizia</h2>
          <GeneralCard general={data.general} onSaved={(general) => setData((d) => ({ ...d, general }))} />
        </>
      )}
    </>
  );
}

function SourceCard({ source, onSaved }) {
  const [values, setValues] = useState({});
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null); // { ok, text }

  const save = async (patch) => {
    setBusy(true);
    setMessage(null);
    try {
      const updated = await adminApi.updateSource(source.code, patch);
      onSaved(updated);
      setValues({});
      return updated;
    } catch (e) {
      setMessage({ ok: false, text: e.message });
      return null;
    } finally {
      setBusy(false);
    }
  };

  const saveKeys = async (e) => {
    e.preventDefault();
    const credentials = Object.fromEntries(Object.entries(values).filter(([, v]) => v.trim() !== ''));
    if (Object.keys(credentials).length === 0) return;
    if (await save({ credentials })) setMessage({ ok: true, text: 'Chiavi salvate.' });
  };

  const clearKeys = async () => {
    if (!window.confirm(`Cancellare le chiavi di ${source.name}?`)) return;
    const credentials = Object.fromEntries(source.credentials.map((c) => [c.name, '']));
    if (await save({ credentials })) setMessage({ ok: true, text: 'Chiavi cancellate.' });
  };

  const test = async () => {
    setBusy(true);
    setMessage(null);
    try {
      const r = await adminApi.testSource(source.code);
      setMessage({ ok: r.ok, text: r.message });
    } catch (e) {
      setMessage({ ok: false, text: e.message });
    } finally {
      setBusy(false);
    }
  };

  const hasCredentials = source.credentials.length > 0;
  const anyConfigured = source.credentials.some((c) => c.configured);
  const testable = ['ADZUNA', 'JOOBLE', 'SUBITO', 'LINKEDIN'].includes(source.code);

  return (
    <section className="card settings-source">
      <div className="card-head">
        <div>
          <h2>
            {source.name}{' '}
            {hasCredentials && (
              <span className={`chip ${source.available ? 'chip-new' : 'chip-warn'}`}>
                {source.available ? 'chiavi configurate' : 'chiavi mancanti'}
              </span>
            )}
          </h2>
          <p className="muted small">{source.description}</p>
        </div>
        <label className="switch">
          <input type="checkbox" checked={source.enabled} disabled={busy} onChange={(e) => save({ enabled: e.target.checked })} />
          {source.enabled ? 'Attiva' : 'Spenta'}
        </label>
      </div>

      {hasCredentials && (
        <form onSubmit={saveKeys}>
          <p className="small muted">{KEY_HELP[source.code]}</p>
          <div className="cred-grid">
            {source.credentials.map((c) => (
              <div className="field" key={c.name}>
                <label htmlFor={`${source.code}-${c.name}`}>{c.label}</label>
                <input
                  id={`${source.code}-${c.name}`}
                  type="password"
                  autoComplete="off"
                  placeholder={c.configured ? `Salvata (${c.masked}) - scrivi per sostituirla` : 'Non impostata'}
                  value={values[c.name] ?? ''}
                  onChange={(e) => setValues((v) => ({ ...v, [c.name]: e.target.value }))}
                />
              </div>
            ))}
          </div>
          <div className="actions">
            <button className="primary small" type="submit" disabled={busy || Object.values(values).every((v) => !v?.trim())}>
              Salva chiavi
            </button>
            {testable && (
              <button className="secondary small" type="button" onClick={test} disabled={busy || !source.available}>
                Prova connessione
              </button>
            )}
            {anyConfigured && (
              <button className="danger small" type="button" onClick={clearKeys} disabled={busy}>
                Cancella chiavi
              </button>
            )}
          </div>
        </form>
      )}

      {!hasCredentials && testable && (
        <div className="actions">
          <button className="secondary small" type="button" onClick={test} disabled={busy}>
            Prova connessione
          </button>
        </div>
      )}

      {source.usage && <p className="small muted" style={{ marginTop: '0.7rem', marginBottom: 0 }}>{source.usage}</p>}
      {busy && <p className="small muted">Attendere…</p>}
      {message && <div className={`test-result ${message.ok ? 'ok' : 'ko'}`}>{message.text}</div>}
    </section>
  );
}

function GeneralCard({ general, onSaved }) {
  const [form, setForm] = useState(general);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);

  const save = async (e) => {
    e.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      const saved = await adminApi.updateGeneral({ ...form, retentionDays: Number(form.retentionDays) });
      onSaved(saved);
      setForm(saved);
      setMessage({ ok: true, text: 'Impostazioni salvate.' });
    } catch (err) {
      setMessage({ ok: false, text: err.message });
    } finally {
      setBusy(false);
    }
  };

  const cleanupNow = async () => {
    if (!window.confirm(`Eliminare ora gli annunci non più ritrovati da ${general.retentionDays} giorni?`)) return;
    setBusy(true);
    setMessage(null);
    try {
      const r = await adminApi.cleanup();
      setMessage({ ok: true, text: `Pulizia completata: ${r.adsDeleted} annunci e ${r.runsDeleted} esecuzioni eliminati.` });
    } catch (err) {
      setMessage({ ok: false, text: err.message });
    } finally {
      setBusy(false);
    }
  };

  return (
    <form className="card" onSubmit={save}>
      <label className="switch" style={{ marginBottom: '0.4rem' }}>
        <input
          type="checkbox"
          checked={form.schedulerEnabled}
          onChange={(e) => setForm((f) => ({ ...f, schedulerEnabled: e.target.checked }))}
        />
        Esecuzioni automatiche dei robot
      </label>
      <p className="small muted">
        Ogni minuto il portale avvia i robot attivi secondo la loro frequenza (ogni ora, 6 ore, 12 ore, una volta al giorno).
        Spegnendolo i robot partono solo con "Esegui ora".
      </p>
      <div className="field" style={{ maxWidth: 320 }}>
        <label htmlFor="retention">Pulizia annunci (giorni)</label>
        <input
          id="retention"
          type="number"
          min={7}
          max={3650}
          value={form.retentionDays}
          onChange={(e) => setForm((f) => ({ ...f, retentionDays: e.target.value }))}
        />
        <small className="muted">Ogni notte si eliminano gli annunci che nessun robot ritrova da più di questi giorni.</small>
      </div>
      <div className="actions" style={{ display: 'flex', gap: '0.5rem' }}>
        <button className="primary small" type="submit" disabled={busy}>
          Salva
        </button>
        <button className="secondary small" type="button" onClick={cleanupNow} disabled={busy}>
          Esegui pulizia ora
        </button>
      </div>
      {message && <div className={`test-result ${message.ok ? 'ok' : 'ko'}`}>{message.text}</div>}
    </form>
  );
}

const EMPTY_SMTP = { host: '', port: '', username: '', password: '', from: '', security: 'STARTTLS' };

/** Parametri SMTP. Host vuoto = email simulate con Mailpit (http://localhost:8025). */
function SmtpCard() {
  const [saved, setSaved] = useState(null);
  const [form, setForm] = useState(EMPTY_SMTP);
  const [testTo, setTestTo] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);

  const apply = (s) => {
    setSaved(s);
    setForm({ host: s.host, port: s.port ?? '', username: s.username, password: '', from: s.from, security: s.security });
  };

  useEffect(() => {
    adminApi.smtp().then(apply).catch((e) => setMessage({ ok: false, text: e.message }));
  }, []);

  if (!saved) return <p className="muted">Caricamento…</p>;

  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));

  const run = async (fn) => {
    setBusy(true);
    setMessage(null);
    try {
      await fn();
    } catch (e) {
      setMessage({ ok: false, text: e.message });
    } finally {
      setBusy(false);
    }
  };

  const save = (e) => {
    e.preventDefault();
    run(async () => {
      const body = {
        host: form.host.trim(),
        port: form.port === '' ? null : Number(form.port),
        username: form.username.trim(),
        password: form.password === '' ? null : form.password, // vuoto = invariata
        from: form.from.trim(),
        security: form.security,
      };
      apply(await adminApi.updateSmtp(body));
      setMessage({ ok: true, text: body.host ? 'Parametri SMTP salvati.' : 'SMTP svuotato: le email tornano a Mailpit.' });
    });
  };

  const clearAll = () => {
    if (!window.confirm('Svuotare i parametri SMTP? Le email torneranno simulate con Mailpit.')) return;
    run(async () => {
      apply(await adminApi.updateSmtp({ host: '' }));
      setMessage({ ok: true, text: 'SMTP svuotato: le email tornano a Mailpit.' });
    });
  };

  const test = () =>
    run(async () => {
      const r = await adminApi.testSmtp(testTo.trim());
      setMessage({ ok: r.ok, text: r.message });
    });

  return (
    <form className="card" onSubmit={save}>
      <p className="small muted">
        {saved.simulated ? (
          <>
            <span className="chip chip-warn">Simulazione</span> Nessun SMTP configurato: le email del portale vengono
            catturate da <a href="http://localhost:8025" target="_blank" rel="noreferrer">Mailpit</a> e non arrivano a
            nessuno. Compila i campi per inviarle davvero.
          </>
        ) : (
          <>
            <span className="chip chip-new">Attivo</span> Le email partono da {saved.host}. Svuota l'host per tornare
            alla simulazione con Mailpit.
          </>
        )}
      </p>
      <div className="cred-grid smtp-grid">
        <div className="field">
          <label htmlFor="smtp-host">Host</label>
          <input id="smtp-host" value={form.host} onChange={set('host')} placeholder="es. smtp.gmail.com" />
        </div>
        <div className="field">
          <label htmlFor="smtp-port">Porta</label>
          <input id="smtp-port" type="number" min={1} max={65535} value={form.port} onChange={set('port')}
                 placeholder={form.security === 'SSL' ? '465' : form.security === 'NONE' ? '25' : '587'} />
        </div>
        <div className="field">
          <label htmlFor="smtp-security">Sicurezza</label>
          <select id="smtp-security" value={form.security} onChange={set('security')}>
            <option value="STARTTLS">STARTTLS (porta 587)</option>
            <option value="SSL">SSL/TLS (porta 465)</option>
            <option value="NONE">Nessuna</option>
          </select>
        </div>
        <div className="field">
          <label htmlFor="smtp-user">Utente</label>
          <input id="smtp-user" autoComplete="off" value={form.username} onChange={set('username')} />
        </div>
        <div className="field">
          <label htmlFor="smtp-pass">Password</label>
          <input id="smtp-pass" type="password" autoComplete="new-password" value={form.password} onChange={set('password')}
                 placeholder={saved.passwordSet ? `Salvata (${saved.passwordMasked}) - scrivi per sostituirla` : 'Non impostata'} />
        </div>
        <div className="field">
          <label htmlFor="smtp-from">Mittente</label>
          <input id="smtp-from" value={form.from} onChange={set('from')} placeholder="JobFinder <noreply@tuodominio.it>" />
        </div>
      </div>
      <div className="actions" style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
        <button className="primary small" type="submit" disabled={busy}>
          Salva SMTP
        </button>
        {!saved.simulated && (
          <button className="danger small" type="button" onClick={clearAll} disabled={busy}>
            Svuota (torna a Mailpit)
          </button>
        )}
      </div>
      <div className="smtp-test">
        <input type="email" value={testTo} onChange={(e) => setTestTo(e.target.value)}
               placeholder="Destinatario della prova (vuoto = la tua email)" aria-label="Destinatario dell'email di prova" />
        <button className="secondary small" type="button" onClick={test} disabled={busy}>
          Invia email di prova
        </button>
      </div>
      {busy && <p className="small muted">Attendere…</p>}
      {message && <div className={`test-result ${message.ok ? 'ok' : 'ko'}`}>{message.text}</div>}
    </form>
  );
}
