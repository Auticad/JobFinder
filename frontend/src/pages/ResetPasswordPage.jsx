import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { authApi } from '../api/client.js';
import AuthLayout from '../components/AuthLayout.jsx';
import NewPasswordFields, { passwordProblem } from '../components/NewPasswordFields.jsx';

/** Arrivo dal link dell'email di recupero: /reset-password?token=… */
export default function ResetPasswordPage() {
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';
  const navigate = useNavigate();
  const [username, setUsername] = useState(null);
  const [invalid, setInvalid] = useState('');
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!token) {
      setInvalid('Link non valido: aprilo di nuovo dall\'email');
      return;
    }
    authApi
      .checkReset(token)
      .then((r) => setUsername(r.username))
      .catch((e) => setInvalid(e.message));
  }, [token]);

  async function submit(e) {
    e.preventDefault();
    setError('');
    const problem = passwordProblem(password, confirm, username);
    if (problem) return setError(problem);
    setSaving(true);
    try {
      const res = await authApi.resetPassword(token, password);
      navigate('/login', { replace: true, state: { notice: res.message } });
    } catch (err) {
      setError(err.message);
      setSaving(false);
    }
  }

  return (
    <AuthLayout>
      <form className="login-card" onSubmit={submit} noValidate>
        <h2>Nuova password</h2>
        {invalid ? (
          <>
            <div className="alert" role="alert">{invalid}</div>
            <p className="login-links">
              <Link to="/forgot-password">Chiedi un nuovo link</Link>
            </p>
          </>
        ) : username === null ? (
          <p className="muted">Verifica del link…</p>
        ) : (
          <>
            <p className="muted">
              Scegli la nuova password per l'utente <strong>{username}</strong>.
            </p>
            {error && <div className="alert" role="alert">{error}</div>}
            <NewPasswordFields
              password={password}
              confirm={confirm}
              onPassword={setPassword}
              onConfirm={setConfirm}
              disabled={saving}
            />
            <button type="submit" className="primary" disabled={saving}>
              {saving ? 'Salvataggio…' : 'Salva la password'}
            </button>
          </>
        )}
        <p className="login-links">
          <Link to="/login">Torna all'accesso</Link>
        </p>
      </form>
    </AuthLayout>
  );
}
