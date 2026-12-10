import { useState } from 'react';
import { authApi, profileApi } from '../api/client.js';
import { useAuth } from '../context/AuthContext.jsx';
import NewPasswordFields, { passwordProblem } from '../components/NewPasswordFields.jsx';

export default function ProfilePage() {
  const { user } = useAuth();
  return (
    <>
      <header className="page-header">
        <div>
          <h1>Il mio profilo</h1>
          <p className="muted">I tuoi dati e la password di accesso.</p>
        </div>
      </header>
      <div className="profile-grid">
        <ProfileForm key={user.id} />
        <PasswordForm />
      </div>
    </>
  );
}

function ProfileForm() {
  const { user, setUser } = useAuth();
  const [form, setForm] = useState({
    firstName: user.firstName ?? '',
    lastName: user.lastName ?? '',
    email: user.email ?? '',
  });
  const [msg, setMsg] = useState(null);
  const [saving, setSaving] = useState(false);
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));

  async function submit(e) {
    e.preventDefault();
    setMsg(null);
    if (!form.email.trim()) return setMsg({ error: true, text: 'L\'email è obbligatoria' });
    setSaving(true);
    try {
      setUser(await profileApi.update(form));
      setMsg({ text: 'Profilo salvato' });
    } catch (err) {
      setMsg({ error: true, text: err.message });
    } finally {
      setSaving(false);
    }
  }

  return (
    <form className="card stack-form" onSubmit={submit} noValidate>
      <h2>Dati personali</h2>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}
      <label htmlFor="p-username">Username</label>
      <input id="p-username" value={user.username} disabled />
      <p className="field-hint">Lo username non si può cambiare.</p>
      <label htmlFor="p-first">Nome</label>
      <input id="p-first" autoComplete="given-name" value={form.firstName} onChange={set('firstName')} disabled={saving} />
      <label htmlFor="p-last">Cognome</label>
      <input id="p-last" autoComplete="family-name" value={form.lastName} onChange={set('lastName')} disabled={saving} />
      <label htmlFor="p-email">Email</label>
      <input id="p-email" type="email" autoComplete="email" value={form.email} onChange={set('email')} disabled={saving} />
      <p className="field-hint">Qui arrivano le notifiche e il link per recuperare la password.</p>
      <div className="actions">
        <button type="submit" className="primary small" disabled={saving}>
          {saving ? 'Salvataggio…' : 'Salva'}
        </button>
      </div>
    </form>
  );
}

function PasswordForm() {
  const { user, startSession } = useAuth();
  const [current, setCurrent] = useState('');
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [msg, setMsg] = useState(null);
  const [saving, setSaving] = useState(false);

  async function submit(e) {
    e.preventDefault();
    setMsg(null);
    if (!current) return setMsg({ error: true, text: 'Inserisci la password attuale' });
    const problem = passwordProblem(password, confirm, user.username);
    if (problem) return setMsg({ error: true, text: problem });
    setSaving(true);
    try {
      startSession(await authApi.changePassword(current, password));
      setCurrent('');
      setPassword('');
      setConfirm('');
      setMsg({ text: 'Password cambiata. Le altre sessioni aperte (altri browser o dispositivi) sono state chiuse.' });
    } catch (err) {
      setMsg({ error: true, text: err.message });
    } finally {
      setSaving(false);
    }
  }

  return (
    <form className="card stack-form" onSubmit={submit} noValidate>
      <h2>Cambia password</h2>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}
      <label htmlFor="pw-current">Password attuale</label>
      <input
        id="pw-current"
        type="password"
        autoComplete="current-password"
        value={current}
        onChange={(e) => setCurrent(e.target.value)}
        disabled={saving}
      />
      <NewPasswordFields
        idPrefix="pw"
        password={password}
        confirm={confirm}
        onPassword={setPassword}
        onConfirm={setConfirm}
        disabled={saving}
      />
      <div className="actions">
        <button type="submit" className="primary small" disabled={saving}>
          {saving ? 'Salvataggio…' : 'Cambia password'}
        </button>
      </div>
    </form>
  );
}
