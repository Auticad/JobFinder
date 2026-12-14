import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { notificationsApi } from '../api/client.js';
import { formatDateTime } from '../labels.js';

const POLL_MS = 60_000;
const ICONS = { NEW_ADS: '🆕', ROBOT_FAILING: '⚠️', INTERVIEW_REMINDER: '📅', STALLED_APPLICATIONS: '⏳' };

/** Campanella nella barra laterale: numero di notifiche non lette e ultime notifiche in un pannello. */
export default function NotificationBell() {
  const [unread, setUnread] = useState(0);
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState(null);
  const ref = useRef();
  const navigate = useNavigate();
  const location = useLocation();

  const refreshCount = useCallback(() => {
    notificationsApi.unreadCount().then((r) => setUnread(r.unread)).catch(() => {});
  }, []);

  // conteggio aggiornato ogni minuto e a ogni cambio pagina
  useEffect(() => {
    refreshCount();
    const t = setInterval(refreshCount, POLL_MS);
    return () => clearInterval(t);
  }, [refreshCount, location.pathname]);

  useEffect(() => {
    if (!open) return;
    notificationsApi.list(10).then((r) => {
      setItems(r.items);
      setUnread(r.unread);
    });
    const close = (e) => ref.current && !ref.current.contains(e.target) && setOpen(false);
    const esc = (e) => e.key === 'Escape' && setOpen(false);
    document.addEventListener('mousedown', close);
    document.addEventListener('keydown', esc);
    return () => {
      document.removeEventListener('mousedown', close);
      document.removeEventListener('keydown', esc);
    };
  }, [open]);

  async function openItem(n) {
    if (!n.read) {
      await notificationsApi.read(n.id).catch(() => {});
      setUnread((u) => Math.max(0, u - 1));
    }
    setOpen(false);
    if (n.link) navigate(n.link);
  }

  async function readAll() {
    await notificationsApi.readAll();
    setUnread(0);
    setItems((list) => list?.map((n) => ({ ...n, read: true })));
  }

  return (
    <div className="bell" ref={ref}>
      <button
        className="bell-button"
        onClick={() => setOpen((o) => !o)}
        aria-label={unread ? `Notifiche: ${unread} da leggere` : 'Notifiche'}
        aria-expanded={open}
      >
        <span aria-hidden>🔔</span>
        {unread > 0 && <span className="bell-badge">{unread > 99 ? '99+' : unread}</span>}
      </button>
      {open && (
        <div className="bell-panel" role="dialog" aria-label="Notifiche">
          <div className="bell-head">
            <strong>Notifiche</strong>
            {unread > 0 && (
              <button className="link-button" onClick={readAll}>
                Segna tutte come lette
              </button>
            )}
          </div>
          {!items && <p className="small muted bell-empty">Caricamento…</p>}
          {items && items.length === 0 && <p className="small muted bell-empty">Nessuna notifica.</p>}
          {items && items.length > 0 && (
            <ul className="bell-list">
              {items.map((n) => (
                <li key={n.id}>
                  <button className={`bell-item ${n.read ? '' : 'unread'}`} onClick={() => openItem(n)}>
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
          <Link className="bell-all" to="/notifications" onClick={() => setOpen(false)}>
            Tutte le notifiche e preferenze email →
          </Link>
        </div>
      )}
    </div>
  );
}
