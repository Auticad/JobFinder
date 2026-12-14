import { useState } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext.jsx';

export default function LoginPage() {
  const { user, login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  if (user) return <Navigate to={user.mustChangePassword ? '/change-password' : '/'} replace />;

  async function handleSubmit(e) {
    e.preventDefault();
    setError('');
    if (!username.trim() || !password) {
      setError('Inserisci username e password');
      return;
    }
    setSubmitting(true);
    try {
      const u = await login(username.trim(), password);
      navigate(u.mustChangePassword ? '/change-password' : location.state?.from?.pathname ?? '/', { replace: true });
    } catch (err) {
      setError(err.message);
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="login-layout">
      <section className="login-hero">
        <div className="brand">
          <span className="brand-mark">J</span> JobFinder
        </div>
        <h1>Trova il lavoro giusto per te.</h1>
        <p>Cerca tra gli annunci, salva le offerte che ti interessano e tieni traccia delle tue candidature.</p>
      </section>

      <section className="login-panel">
        <form className="login-card" onSubmit={handleSubmit} noValidate>
          <h2>Accedi</h2>
          <p className="muted">Inserisci le tue credenziali per continuare</p>
          {location.state?.notice && <div className="notice">{location.state.notice}</div>}

          {error && (
            <div className="alert" role="alert">
              {error}
            </div>
          )}

          <label htmlFor="username">Username o email</label>
          <input
            id="username"
            type="text"
            autoComplete="username"
            autoFocus
            value={username}
            onChange={(e) => setUsername(e.target.value)}
            disabled={submitting}
          />

          <label htmlFor="password">Password</label>
          <div className="password-field">
            <input
              id="password"
              type={showPassword ? 'text' : 'password'}
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              disabled={submitting}
            />
            <button
              type="button"
              className="link-button"
              onClick={() => setShowPassword((v) => !v)}
              aria-label={showPassword ? 'Nascondi password' : 'Mostra password'}
            >
              {showPassword ? 'Nascondi' : 'Mostra'}
            </button>
          </div>

          <button type="submit" className="primary" disabled={submitting}>
            {submitting ? 'Accesso in corso…' : 'Accedi'}
          </button>
          <p className="login-links">
            <Link to="/forgot-password">Password dimenticata?</Link>
          </p>
        </form>
      </section>
    </div>
  );
}
