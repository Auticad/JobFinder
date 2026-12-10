import { useCallback, useEffect, useState } from 'react';
import { adminRunsApi, adminUsersApi } from '../api/client.js';
import { RUN_STATUS, SOURCE_RUN_STATUS, formatDateTime, formatDuration } from '../labels.js';

const TILES = [
  ['SUCCESS', 'Completate'],
  ['PARTIAL', 'Con errori'],
  ['FAILED', 'Fallite'],
  ['SKIPPED', 'Senza fonti'],
];

/** Monitoraggio globale delle esecuzioni (solo admin), aggiornato ogni 30 secondi. */
export default function AdminRunsPage() {
  const [filters, setFilters] = useState({ status: '', username: '' });
  const [data, setData] = useState(null);
  const [users, setUsers] = useState([]);
  const [error, setError] = useState('');
  const [updatedAt, setUpdatedAt] = useState(null);

  const load = useCallback(() => {
    adminRunsApi
      .overview({ ...filters, limit: 50 })
      .then((d) => {
        setData(d);
        setError('');
        setUpdatedAt(new Date());
      })
      .catch((e) => setError(e.message));
  }, [filters]);

  useEffect(() => {
    load();
    const t = setInterval(load, 30000);
    return () => clearInterval(t);
  }, [load]);

  useEffect(() => {
    adminUsersApi.list().then(setUsers).catch(() => {});
  }, []);

  const set = (k) => (e) => setFilters((f) => ({ ...f, [k]: e.target.value }));

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Esecuzioni</h1>
          <p className="muted">I robot di tutti gli utenti e lo stato delle fonti.</p>
        </div>
        <div className="header-side">
          {updatedAt && (
            <span className="small muted">
              Aggiornato alle {updatedAt.toLocaleTimeString('it-IT', { hour: '2-digit', minute: '2-digit' })}
            </span>
          )}
          <button className="secondary small" onClick={load}>
            Aggiorna
          </button>
        </div>
      </header>
      {error && <div className="alert">{error}</div>}
      {!data && !error && <p className="muted">Caricamento…</p>}
      {data && (
        <>
          <h2 className="section-title">Ultime 24 ore</h2>
          <div className="stat-grid">
            {TILES.map(([k, label]) => (
              <button
                key={k}
                type="button"
                className={`stat-tile${filters.status === k ? ' selected' : ''}`}
                onClick={() => setFilters((f) => ({ ...f, status: f.status === k ? '' : k }))}
                aria-pressed={filters.status === k}
                title="Mostra solo queste esecuzioni"
              >
                <span className="stat-value">{data.last24h[k] ?? 0}</span>
                <span className="stat-label">{label}</span>
              </button>
            ))}
            <div className="stat-tile static">
              <span className="stat-value">{data.newAds24h}</span>
              <span className="stat-label">Annunci nuovi</span>
            </div>
          </div>

          {data.running.length > 0 && (
            <div className="notice">
              ⏳ In corso ora:{' '}
              {data.running.map((r, i) => (
                <span key={r.id}>
                  {i > 0 && ', '}
                  <strong>{r.robotName}</strong> ({r.username}, dalle {formatDateTime(r.startedAt)})
                </span>
              ))}
            </div>
          )}

          {data.failingRobots.length > 0 && (
            <div className="alert">
              <strong>Robot che falliscono di fila</strong>
              <ul className="plain-list">
                {data.failingRobots.map((r) => (
                  <li key={r.robotId}>
                    {r.robotName} <span className="muted">({r.username})</span>: {r.failureStreak} esecuzioni fallite
                    {!r.active && ' · in pausa'}
                    {r.lastMessage && <span className="small"> · {r.lastMessage}</span>}
                  </li>
                ))}
              </ul>
            </div>
          )}

          <h2 className="section-title">Fonti (ultimi 7 giorni)</h2>
          <div className="card no-pad">
            <table className="table">
              <thead>
                <tr>
                  <th>Fonte</th>
                  <th className="num">Letture</th>
                  <th className="num">Riuscite</th>
                  <th className="num">Errori</th>
                  <th className="num">Saltate</th>
                  <th className="num">Annunci letti</th>
                  <th className="num">Tempo medio</th>
                  <th>Ultimo esito</th>
                </tr>
              </thead>
              <tbody>
                {data.sources.map((s) => (
                  <tr key={s.code}>
                    <td>
                      <strong>{s.name}</strong>
                      {!s.enabled && <span className="chip chip-warn">disattivata</span>}
                    </td>
                    <td className="num">{s.runs}</td>
                    <td className="num">{s.success}</td>
                    <td className={`num${s.failed > 0 ? ' danger-text' : ''}`}>{s.failed}</td>
                    <td className="num">{s.skipped}</td>
                    <td className="num">{s.fetched.toLocaleString('it-IT')}</td>
                    <td className="num">{s.avgMs ? formatDuration(s.avgMs) : '–'}</td>
                    <td>
                      {s.lastStatus ? (
                        <>
                          <span className={`run-status src-${s.lastStatus.toLowerCase()}`}>
                            {SOURCE_RUN_STATUS[s.lastStatus] ?? s.lastStatus}
                          </span>{' '}
                          <span className="small muted">{formatDateTime(s.lastAt)}</span>
                          {s.lastStatus !== 'SUCCESS' && s.lastMessage && <div className="small muted">{s.lastMessage}</div>}
                        </>
                      ) : (
                        <span className="small muted">mai usata</span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="section-head">
            <h2 className="section-title">Esecuzioni recenti</h2>
            <div className="filters-inline">
              <label className="field-inline">
                Esito
                <select value={filters.status} onChange={set('status')}>
                  <option value="">Tutti</option>
                  {Object.entries(RUN_STATUS).map(([k, v]) => (
                    <option key={k} value={k}>
                      {v}
                    </option>
                  ))}
                </select>
              </label>
              <label className="field-inline">
                Utente
                <select value={filters.username} onChange={set('username')}>
                  <option value="">Tutti</option>
                  {users.map((u) => (
                    <option key={u.id} value={u.username}>
                      {u.username}
                    </option>
                  ))}
                </select>
              </label>
            </div>
          </div>
          <div className="card no-pad">
            {data.recent.length === 0 ? (
              <p className="muted empty-cell">Nessuna esecuzione con questi filtri.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Inizio</th>
                    <th>Robot</th>
                    <th>Utente</th>
                    <th>Avvio</th>
                    <th>Esito</th>
                    <th className="num">Trovati</th>
                    <th className="num">Nuovi</th>
                    <th className="num">Durata</th>
                  </tr>
                </thead>
                <tbody>
                  {data.recent.map((r) => (
                    <tr key={r.id}>
                      <td className="small">{formatDateTime(r.startedAt)}</td>
                      <td>{r.robotName}</td>
                      <td>{r.username}</td>
                      <td className="small">{r.trigger === 'MANUAL' ? 'Manuale' : 'Programmato'}</td>
                      <td>
                        <span className={`run-status ${r.status.toLowerCase()}`}>{RUN_STATUS[r.status] ?? r.status}</span>
                        {r.message && r.status !== 'SUCCESS' && <div className="small muted">{r.message}</div>}
                      </td>
                      <td className="num">{r.adsFound}</td>
                      <td className="num">{r.adsNew}</td>
                      <td className="num small">
                        {r.finishedAt ? formatDuration(new Date(r.finishedAt) - new Date(r.startedAt)) : '–'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </>
      )}
    </>
  );
}
