import { Link, NavLink, Outlet } from 'react-router-dom';
import { useAuth } from '../context/AuthContext.jsx';
import NotificationBell from './NotificationBell.jsx';

export default function AppLayout() {
  const { user, logout } = useAuth();

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark">J</span> JobFinder
          <NotificationBell />
        </div>
        <nav className="nav">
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
          <NavLink to="/letters">
            <span aria-hidden>✉️</span> Lettere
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
        <div className="sidebar-user">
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
