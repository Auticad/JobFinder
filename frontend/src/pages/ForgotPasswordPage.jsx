import { useState } from 'react';
import { Link } from 'react-router-dom';
import { authApi } from '../api/client.js';
import AuthLayout from '../components/AuthLayout.jsx';

export default function ForgotPasswordPage() {
  const [login, setLogin] = useState('');
  const [done, setDone] = useState('');
  const [error, setError] = useState('');
  const [sending, setSending] = useState(false);

  async function submit(e) {
    e.preventDefault();
    setError('');
    if (!login.trim()) return setError('Inserisci il tuo username o la tua email');
    setSending(true);
    try {
      const res = await authApi.forgotPassword(login.trim());
      setDone(res.message);
    } catch (err) {
      setError(err.message);
    } finally {
      setSending(false);
    }
  }

  return (
    <AuthLayout>
      <form className="login-card" onSubmit={submit} noValidate>
        <h2>Password dimenticata</h2>
        {done ? (
          <>
            <div className="notice" role="status">{done}</div>
            <p className="muted">Il link vale 60 minuti. Se non arriva nulla, controlla lo spam o chiedi all'amministratore.</p>
          </>
        ) : (
          <>
            <p className="muted">Ti mandiamo un'email con il link per scegliere una nuova password.</p>
            {error && <div className="alert" role="alert">{error}</div>}
            <label htmlFor="login">Username o email</label>
            <input
              id="login"
              type="text"
              autoComplete="username"
              autoFocus
              value={login}
              onChange={(e) => setLogin(e.target.value)}
              disabled={sending}
            />
            <button type="submit" className="primary" disabled={sending}>
              {sending ? 'Invio…' : 'Invia il link'}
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
