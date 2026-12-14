import { useEffect, useState } from 'react';
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../context/AuthContext.jsx';
import NotificationBell from './NotificationBell.jsx';

export default function AppLayout() {
  const { user, logout } = useAuth();
  const [menuOpen, setMenuOpen] = useState(false);
  const location = useLocation();

  // Su schermi stretti il menu è a scomparsa: si chiude cambiando pagina o premendo Esc
  useEffect(() => {
    setMenuOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    if (!menuOpen) return undefined;
    const onKey = (e) => {
      if (e.key === 'Escape') setMenuOpen(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [menuOpen]);

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark">J</span> JobFinder
          <NotificationBell />
          <button
            type="button"
            className="menu-toggle"
            aria-expanded={menuOpen}
            aria-controls="menu-principale"
            onClick={() => setMenuOpen((v) => !v)}
          >
            <span aria-hidden>{menuOpen ? '✕' : '☰'}</span> Menu
          </button>
        </div>
        <nav className={`nav${menuOpen ? ' open' : ''}`} id="menu-principale" aria-label="Menu principale"
          onClick={(e) => {
            if (e.target.closest('a')) setMenuOpen(false);
          }}
        >
          <NavLink to="/dashboard">
            <span aria-hidden>📊</span> Panoramica
          </NavLink>
          <NavLink to="/" end>
            <span aria-hidden>🔍</span> Annunci
          </NavLink>
          <NavLink to="/applications">
            <span aria-hidden>📋</span> Candidature
          </NavLink>
          <NavLink to="/robots">
            <span aria-hidden>🤖</span> I miei robot
          </NavLink>
          <NavLink to="/candidate">
            <span aria-hidden>📄</span> CV e profilo
          </NavLink>
          <NavLink to="/cv-versions">
            <span aria-hidden>📝</span> CV adattati
          </NavLink>
          <NavLink to="/letters">
            <span aria-hidden>✉️</span> Lettere
          </NavLink>
          <NavLink to="/training">
            <span aria-hidden>🎤</span> Allenamento
          </NavLink>
          <NavLink to="/simulation">
            <span aria-hidden>🎬</span> Simulazione colloquio
          </NavLink>
          <NavLink to="/ranking">
            <span aria-hidden>🏆</span> Classifica
          </NavLink>
          <NavLink to="/evaluations">
            <span aria-hidden>🎯</span> Valutazioni CV
          </NavLink>
          {user.role === 'ADMIN' && (
            <>
              <div className="nav-section">Amministrazione</div>
              <NavLink to="/admin/users">
                <span aria-hidden>👥</span> Utenti
              </NavLink>
              <NavLink to="/admin/runs">
                <span aria-hidden>📈</span> Esecuzioni
              </NavLink>
              <NavLink to="/settings">
                <span aria-hidden>⚙️</span> Impostazioni
              </NavLink>
            </>
          )}
        </nav>
        <div className={`sidebar-user${menuOpen ? ' open' : ''}`}>
          <Link to="/profile" className="sidebar-user-name" title="Il mio profilo">
            {[user.firstName, user.lastName].filter(Boolean).join(' ') || user.username}
          </Link>
          <div className="sidebar-user-role">{user.role === 'ADMIN' ? 'Amministratore' : 'Utente'}</div>
          <button className="secondary small" onClick={logout}>
            Esci
          </button>
        </div>
      </aside>
      <main className="main">
        <Outlet />
      </main>
    </div>
  );
}
