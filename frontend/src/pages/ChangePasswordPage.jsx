import { useState } from 'react';
import { Navigate, useNavigate } from 'react-router-dom';
import { authApi } from '../api/client.js';
import { useAuth } from '../context/AuthContext.jsx';
import AuthLayout from '../components/AuthLayout.jsx';
import NewPasswordFields, { passwordProblem } from '../components/NewPasswordFields.jsx';

/** Cambio obbligatorio della password temporanea, al primo accesso o dopo un reset dell'amministratore. */
export default function ChangePasswordPage() {
  const { user, loading, startSession, logout } = useAuth();
  const navigate = useNavigate();
  const [current, setCurrent] = useState('');
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  if (loading) return <div className="page-center">Caricamento…</div>;
  if (!user) return <Navigate to="/login" replace />;
  // già cambiata (anche subito dopo il salvataggio): si va agli annunci
  if (!user.mustChangePassword) return <Navigate to="/" replace />;

  async function submit(e) {
    e.preventDefault();
    setError('');
    if (!current) return setError('Inserisci la password temporanea');
    const problem = passwordProblem(password, confirm, user.username);
    if (problem) return setError(problem);
    setSaving(true);
    try {
      startSession(await authApi.changePassword(current, password));
      navigate('/', { replace: true });
    } catch (err) {
      setError(err.message);
      setSaving(false);
    }
  }

  return (
    <AuthLayout>
      <form className="login-card" onSubmit={submit} noValidate>
        <h2>Scegli la tua password</h2>
        <p className="muted">
          Ciao {user.firstName || user.username}, stai usando una password temporanea. Prima di continuare scegline una
          personale.
        </p>
        {error && <div className="alert" role="alert">{error}</div>}
        <label htmlFor="current-password">Password temporanea</label>
        <input
          id="current-password"
          type="password"
          autoComplete="current-password"
          autoFocus
          value={current}
          onChange={(e) => setCurrent(e.target.value)}
          disabled={saving}
        />
        <NewPasswordFields
          password={password}
          confirm={confirm}
          onPassword={setPassword}
          onConfirm={setConfirm}
          disabled={saving}
        />
        <button type="submit" className="primary" disabled={saving}>
          {saving ? 'Salvataggio…' : 'Salva e continua'}
        </button>
        <p className="login-links">
          <button type="button" className="link-button" onClick={logout}>
            Esci
          </button>
        </p>
      </form>
    </AuthLayout>
  );
}
