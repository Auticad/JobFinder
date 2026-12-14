import { Fragment, useEffect, useState } from 'react';
import { adminUsersApi } from '../api/client.js';
import { useAuth } from '../context/AuthContext.jsx';
import { formatDateTime } from '../labels.js';

const EMPTY = { username: '', email: '', firstName: '', lastName: '', role: 'USER', sendEmail: true };
const ROLE = { USER: 'Utente', ADMIN: 'Amministratore' };

export default function AdminUsersPage() {
  const { user: me } = useAuth();
  const [users, setUsers] = useState(null);
  const [error, setError] = useState('');
  const [creating, setCreating] = useState(false);
  const [panel, setPanel] = useState(null); // { type: 'edit' | 'reset', id }
  const [credentials, setCredentials] = useState(null);

  const load = () => adminUsersApi.list().then(setUsers).catch((e) => setError(e.message));
  useEffect(() => {
    load();
  }, []);

  function replace(u) {
    setUsers((list) => list.map((x) => (x.id === u.id ? u : x)));
  }

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Utenti</h1>
          <p className="muted">
            Chi può usare JobFinder. I nuovi utenti ricevono una password temporanea da cambiare al primo accesso.
          </p>
        </div>
        {!creating && (
          <button className="primary small" onClick={() => setCreating(true)}>
            + Nuovo utente
          </button>
        )}
      </header>
      {error && <div className="alert">{error}</div>}

      {credentials && <CredentialsBox data={credentials} onClose={() => setCredentials(null)} />}

      {creating && (
        <CreateUserForm
          onCancel={() => setCreating(false)}
          onCreated={(res) => {
            setCreating(false);
            setUsers((list) => [...(list ?? []), res.user]);
            setCredentials({ ...res, reason: 'created' });
          }}
        />
      )}

      {!users && !error && <p className="muted">Caricamento…</p>}
      {users && (
        <div className="card no-pad">
          <table className="table users-table">
            <thead>
              <tr>
                <th>Utente</th>
                <th>Ruolo</th>
                <th>Stato</th>
                <th className="num">Robot</th>
                <th>Ultimo accesso</th>
                <th><span className="sr-only">Azioni</span></th>
              </tr>
            </thead>
            <tbody>
              {users.map((u) => {
                const open = panel?.id === u.id;
                return (
                  <Fragment key={u.id}>
                    <tr className={open ? 'open' : undefined}>
                      <td>
                        <strong>{[u.firstName, u.lastName].filter(Boolean).join(' ') || u.username}</strong>
                        <div className="small muted">
                          {u.username}
                          {u.id === me.id && ' (sei tu)'} · {u.email}
                        </div>
                      </td>
                      <td>{ROLE[u.role] ?? u.role}</td>
                      <td>
                        <span className={`status ${u.enabled ? 'on' : 'off'}`}>{u.enabled ? 'Attivo' : 'Disattivato'}</span>
                        {u.mustChangePassword && <div className="small muted">Password temporanea</div>}
                      </td>
                      <td className="num" title={`${u.activeRobots} attivi su ${u.robots}`}>
                        {u.activeRobots}/{u.robots}
                      </td>
                      <td className="small">{u.lastLoginAt ? formatDateTime(u.lastLoginAt) : <span className="muted">mai</span>}</td>
                      <td className="row-actions">
                        <button
                          className="secondary small"
                          aria-expanded={open && panel.type === 'edit'}
                          onClick={() => setPanel(open && panel.type === 'edit' ? null : { type: 'edit', id: u.id })}
                        >
                          Modifica
                        </button>
                        <button
                          className="secondary small"
                          aria-expanded={open && panel.type === 'reset'}
                          onClick={() => setPanel(open && panel.type === 'reset' ? null : { type: 'reset', id: u.id })}
                        >
                          Nuova password
                        </button>
                      </td>
                    </tr>
                    {open && (
                      <tr className="open">
                        <td colSpan={6}>
                          {panel.type === 'edit' ? (
                            <EditUserForm
                              user={u}
                              self={u.id === me.id}
                              onCancel={() => setPanel(null)}
                              onSaved={(saved) => {
                                replace(saved);
                                setPanel(null);
                              }}
                            />
                          ) : (
                            <ResetPasswordPanel
                              user={u}
                              onCancel={() => setPanel(null)}
                              onDone={(res) => {
                                replace(res.user);
                                setPanel(null);
                                setCredentials({ ...res, reason: 'reset' });
                              }}
                            />
                          )}
                        </td>
                      </tr>
                    )}
                  </Fragment>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}

function CredentialsBox({ data, onClose }) {
  const [copied, setCopied] = useState(false);
  const u = data.user;
  async function copy() {
    try {
      await navigator.clipboard.writeText(data.temporaryPassword);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }
  return (
    <div className="card credentials-box" role="status">
      <div className="card-head">
        <div>
          <h2>
            {data.reason === 'created' ? `Utente ${u.username} creato` : `Nuova password temporanea per ${u.username}`}
          </h2>
          <p className="muted small">
            Questa password si vede solo ora: comunicala all'utente, che dovrà cambiarla al primo accesso.
          </p>
        </div>
        <button className="link-button" onClick={onClose}>
          Chiudi
        </button>
      </div>
      <div className="temp-password">
        <code>{data.temporaryPassword}</code>
        <button className="secondary small" onClick={copy}>
          {copied ? 'Copiata ✓' : 'Copia'}
        </button>
      </div>
      {data.emailSent && (
        <p className="small">
          ✉️ Credenziali inviate a {u.email}
          {data.emailSimulated && ' (SMTP non configurato: l\'email è nella casella di prova Mailpit)'}.
        </p>
      )}
      {data.emailError && <p className="small danger-text">Email non inviata: {data.emailError}</p>}
    </div>
  );
}

function CreateUserForm({ onCancel, onCreated }) {
  const [form, setForm] = useState(EMPTY);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.type === 'checkbox' ? e.target.checked : e.target.value }));

  async function submit(e) {
    e.preventDefault();
    setError('');
    if (!form.username.trim() || !form.email.trim()) return setError('Username ed email sono obbligatori');
    setSaving(true);
    try {
      onCreated(await adminUsersApi.create(form));
    } catch (err) {
      setError(err.message);
      setSaving(false);
    }
  }

  return (
    <form className="card user-form" onSubmit={submit} noValidate>
      <h2>Nuovo utente</h2>
      {error && <div className="alert" role="alert">{error}</div>}
      <div className="user-form-grid">
        <div className="field">
          <label htmlFor="u-username">Username</label>
          <input id="u-username" autoFocus value={form.username} onChange={set('username')} disabled={saving} />
          <small className="muted">Lettere, numeri, punto, trattino. Non si potrà cambiare.</small>
        </div>
        <div className="field">
          <label htmlFor="u-email">Email</label>
          <input id="u-email" type="email" value={form.email} onChange={set('email')} disabled={saving} />
        </div>
        <div className="field">
          <label htmlFor="u-first">Nome</label>
          <input id="u-first" value={form.firstName} onChange={set('firstName')} disabled={saving} />
        </div>
        <div className="field">
          <label htmlFor="u-last">Cognome</label>
          <input id="u-last" value={form.lastName} onChange={set('lastName')} disabled={saving} />
        </div>
        <div className="field">
          <label htmlFor="u-role">Ruolo</label>
          <select id="u-role" value={form.role} onChange={set('role')} disabled={saving}>
            <option value="USER">Utente</option>
            <option value="ADMIN">Amministratore</option>
          </select>
        </div>
      </div>
      <label className="switch">
        <input type="checkbox" checked={form.sendEmail} onChange={set('sendEmail')} disabled={saving} />
        Invia le credenziali all'utente per email
      </label>
      <p className="small muted">La password temporanea viene generata da JobFinder e mostrata dopo la creazione.</p>
      <div className="actions">
        <button type="submit" className="primary small" disabled={saving}>
          {saving ? 'Creazione…' : 'Crea utente'}
        </button>
        <button type="button" className="secondary small" onClick={onCancel} disabled={saving}>
          Annulla
        </button>
      </div>
    </form>
  );
}

function EditUserForm({ user, self, onCancel, onSaved }) {
  const [form, setForm] = useState({
    email: user.email,
    firstName: user.firstName ?? '',
    lastName: user.lastName ?? '',
    role: user.role,
    enabled: user.enabled,
  });
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.type === 'checkbox' ? e.target.checked : e.target.value }));

  async function submit(e) {
    e.preventDefault();
    setError('');
    setSaving(true);
    try {
      onSaved(await adminUsersApi.update(user.id, form));
    } catch (err) {
      setError(err.message);
      setSaving(false);
    }
  }

  return (
    <form className="user-form inline" onSubmit={submit} noValidate>
      {error && <div className="alert" role="alert">{error}</div>}
      <div className="user-form-grid">
        <div className="field">
          <label htmlFor={`e-email-${user.id}`}>Email</label>
          <input id={`e-email-${user.id}`} type="email" value={form.email} onChange={set('email')} disabled={saving} />
        </div>
        <div className="field">
          <label htmlFor={`e-first-${user.id}`}>Nome</label>
          <input id={`e-first-${user.id}`} value={form.firstName} onChange={set('firstName')} disabled={saving} />
        </div>
        <div className="field">
          <label htmlFor={`e-last-${user.id}`}>Cognome</label>
          <input id={`e-last-${user.id}`} value={form.lastName} onChange={set('lastName')} disabled={saving} />
        </div>
        <div className="field">
          <label htmlFor={`e-role-${user.id}`}>Ruolo</label>
          <select id={`e-role-${user.id}`} value={form.role} onChange={set('role')} disabled={saving || self}>
            <option value="USER">Utente</option>
            <option value="ADMIN">Amministratore</option>
          </select>
        </div>
      </div>
      <label className="switch">
        <input type="checkbox" checked={form.enabled} onChange={set('enabled')} disabled={saving || self} />
        Utente attivo
      </label>
      <p className="small muted">
        {self
          ? 'Non puoi disattivare il tuo utente né togliergli il ruolo di amministratore.'
          : 'Un utente disattivato non può accedere e i suoi robot vengono messi in pausa.'}
      </p>
      <div className="actions">
        <button type="submit" className="primary small" disabled={saving}>
          {saving ? 'Salvataggio…' : 'Salva'}
        </button>
        <button type="button" className="secondary small" onClick={onCancel} disabled={saving}>
          Annulla
        </button>
      </div>
    </form>
  );
}

function ResetPasswordPanel({ user, onCancel, onDone }) {
  const [sendEmail, setSendEmail] = useState(true);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  async function confirm() {
    setError('');
    setSaving(true);
    try {
      onDone(await adminUsersApi.resetPassword(user.id, sendEmail));
    } catch (err) {
      setError(err.message);
      setSaving(false);
    }
  }

  return (
    <div className="user-form inline">
      {error && <div className="alert" role="alert">{error}</div>}
      <p>
        Generare una nuova password temporanea per <strong>{user.username}</strong>? Quella attuale smette subito di
        funzionare e l'utente dovrà sceglierne una nuova al prossimo accesso.
      </p>
      <label className="switch">
        <input type="checkbox" checked={sendEmail} onChange={(e) => setSendEmail(e.target.checked)} disabled={saving} />
        Invia la nuova password a {user.email}
      </label>
      <div className="actions">
        <button className="danger small" onClick={confirm} disabled={saving}>
          {saving ? 'Reimpostazione…' : 'Reimposta password'}
        </button>
        <button className="secondary small" onClick={onCancel} disabled={saving}>
          Annulla
        </button>
      </div>
    </div>
  );
}
