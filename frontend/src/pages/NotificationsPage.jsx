import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { notificationsApi } from '../api/client.js';
import { formatDateTime } from '../labels.js';

const ICONS = { NEW_ADS: '🆕', ROBOT_FAILING: '⚠️', INTERVIEW_REMINDER: '📅', STALLED_APPLICATIONS: '⏳' };

export default function NotificationsPage() {
  const [data, setData] = useState(null);
  const [error, setError] = useState('');
  const navigate = useNavigate();

  const load = () => notificationsApi.list(100).then(setData).catch((e) => setError(e.message));
  useEffect(() => {
    load();
  }, []);

  async function open(n) {
    if (!n.read) await notificationsApi.read(n.id).catch(() => {});
    if (n.link) navigate(n.link);
    else load();
  }

  async function readAll() {
    await notificationsApi.readAll();
    load();
  }

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Notifiche</h1>
          <p className="muted">Annunci nuovi trovati dai robot, robot in errore e preferenze per le email.</p>
        </div>
      </header>

      {error && <div className="alert">{error}</div>}

      <EmailPreferences />

      <div className="results-bar" style={{ marginTop: '1.5rem' }}>
        <h2 className="section-title" style={{ margin: 0 }}>
          Ultime notifiche
        </h2>
        {data?.unread > 0 && (
          <button className="link-button" onClick={readAll}>
            Segna tutte come lette ({data.unread})
          </button>
        )}
      </div>
      {!data && !error && <p className="muted">Caricamento…</p>}
      {data && data.items.length === 0 && (
        <p className="muted">Nessuna notifica: arriveranno quando i tuoi robot troveranno annunci nuovi.</p>
      )}
      {data && data.items.length > 0 && (
        <ul className="notification-list">
          {data.items.map((n) => (
            <li key={n.id}>
              <button className={`bell-item ${n.read ? '' : 'unread'}`} onClick={() => open(n)}>
                <span aria-hidden>{ICONS[n.type] ?? '🔔'}</span>
                <span>
                  <span className="bell-title">{n.title}</span>
                  {n.body && <span className="bell-body">{n.body}</span>}
                  <span className="bell-time">{formatDateTime(n.createdAt)}</span>
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}

function EmailPreferences() {
  const [form, setForm] = useState(null);
  const [info, setInfo] = useState(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);

  useEffect(() => {
    notificationsApi.settings().then((s) => {
      setInfo(s);
      setForm({
        emailDigest: s.emailDigest,
        digestHour: s.digestHour,
        emailFailures: s.emailFailures,
        stalledDays: s.stalledDays,
        emailReminders: s.emailReminders,
      });
    });
  }, []);

  if (!form) return null;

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
      const s = await notificationsApi.updateSettings({
        ...form,
        digestHour: Number(form.digestHour),
        stalledDays: Math.max(0, Math.min(365, Math.trunc(Number(form.stalledDays)) || 0)),
      });
      setInfo(s);
      setMessage({ ok: true, text: 'Preferenze salvate.' });
    });
  };

  const sendNow = () =>
    run(async () => {
      const r = await notificationsApi.sendDigest();
      setMessage({ ok: r.sent, text: r.message });
      setInfo(await notificationsApi.settings());
    });

  return (
    <form className="card" onSubmit={save}>
      <h2>Email</h2>
      <p className="small muted">
        Le email arrivano a <strong>{info.email}</strong>.
        {info.mailSimulated && (
          <>
            {' '}
            L'invio è simulato (SMTP non configurato): le email si leggono su{' '}
            <a href="http://localhost:8025" target="_blank" rel="noreferrer">
              Mailpit
            </a>
            .
          </>
        )}
      </p>
      <label className="switch">
        <input
          type="checkbox"
          checked={form.emailDigest}
          onChange={(e) => setForm((f) => ({ ...f, emailDigest: e.target.checked }))}
        />
        Riepilogo giornaliero degli annunci nuovi
      </label>
      <div className="field-inline" style={{ margin: '0.5rem 0 0.2rem 1.6rem' }}>
        <label htmlFor="digest-hour">Dopo le ore</label>
        <select
          id="digest-hour"
          value={form.digestHour}
          disabled={!form.emailDigest}
          onChange={(e) => setForm((f) => ({ ...f, digestHour: e.target.value }))}
        >
          {Array.from({ length: 24 }, (_, h) => (
            <option key={h} value={h}>
              {String(h).padStart(2, '0')}:00
            </option>
          ))}
        </select>
      </div>
      <p className="small muted" style={{ marginLeft: '1.6rem' }}>
        Una volta al giorno, con gli annunci trovati dall'ultimo riepilogo che non hai ancora visto. Se non ce ne sono,
        non arriva nulla.
        {info.lastDigestAt && ` Ultimo riepilogo: ${formatDateTime(info.lastDigestAt)}.`}
      </p>
      <label className="switch">
        <input
          type="checkbox"
          checked={form.emailFailures}
          onChange={(e) => setForm((f) => ({ ...f, emailFailures: e.target.checked }))}
        />
        Avvisami se un robot fallisce 3 volte di fila
      </label>
      <h3 style={{ marginTop: '1.25rem' }}>Candidature</h3>
      <div className="field-inline" style={{ margin: '0.5rem 0 0.2rem' }}>
        <label htmlFor="stalled-days">Segnala le candidature senza novità da</label>
        <input
          id="stalled-days"
          type="number"
          min={0}
          max={365}
          value={form.stalledDays}
          style={{ width: '5rem' }}
          onChange={(e) => setForm((f) => ({ ...f, stalledDays: e.target.value }))}
        />
        <span>giorni</span>
      </div>
      <p className="small muted">
        Vale per «Candidato», «Colloquio HR» e «Colloquio tecnico». Il portale ti avvisa una volta sola e non sposta né cancella nessuna scheda:
        sei tu a decidere se è ancora in corso o senza risposta. Con 0 l'avviso è spento.
      </p>
      <label className="switch">
        <input
          type="checkbox"
          checked={form.emailReminders}
          onChange={(e) => setForm((f) => ({ ...f, emailReminders: e.target.checked }))}
        />
        Promemoria dei colloqui e delle candidature ferme anche per email
      </label>
      <div className="actions" style={{ display: 'flex', gap: '0.5rem', marginTop: '1rem' }}>
        <button className="primary small" type="submit" disabled={busy}>
          Salva preferenze
        </button>
        <button className="secondary small" type="button" onClick={sendNow} disabled={busy}>
          Inviami ora il riepilogo
        </button>
      </div>
      {message && <div className={`test-result ${message.ok ? 'ok' : 'ko'}`}>{message.text}</div>}
    </form>
  );
}
