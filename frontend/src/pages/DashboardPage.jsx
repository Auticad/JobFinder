import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { dashboardApi } from '../api/client.js';
import { APPLICATION_STATUS, RUN_STATUS, formatDateTime } from '../labels.js';

export default function DashboardPage() {
  const [d, setD] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    dashboardApi.get().then(setD).catch((e) => setError(e.message));
  }, []);

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Panoramica</h1>
          <p className="muted">Come sta andando la tua ricerca.</p>
        </div>
      </header>
      {error && <div className="alert">{error}</div>}
      {!d && !error && <p className="muted">Caricamento…</p>}
      {d && (
        <>
          {d.failingRobots.length > 0 && (
            <div className="alert">
              ⚠️ Robot con esecuzioni fallite di fila:{' '}
              {d.failingRobots.map((r, i) => (
                <span key={r.id}>
                  {i > 0 && ', '}
                  <Link to={`/robots/${r.id}/activity`}>{r.name}</Link> ({r.failures})
                </span>
              ))}
            </div>
          )}

          <div className="stat-grid">
            <Stat label="Annunci nuovi da vedere" value={d.ads.fresh} to="/?state=new" />
            <Stat label="Trovati oggi" value={d.foundToday} to="/?sort=found" />
            <Stat label="Salvati" value={d.ads.saved} to="/?state=saved" />
            <Stat label="Candidature" value={d.ads.applied} to="/applications" />
            <Stat label="Robot attivi" value={`${d.robotsActive} / ${d.robotsTotal}`} to="/robots" />
          </div>

          <div className="dash-grid">
            <section className="card">
              <h2>Annunci trovati per giorno</h2>
              <p className="small muted">Ultimi {d.perDay.length} giorni, ogni annuncio contato il giorno in cui è stato trovato.</p>
              <DayBars days={d.perDay} />
            </section>

            <section className="card">
              <h2>Per fonte (ultimi 30 giorni)</h2>
              {d.bySource.length === 0 ? (
                <p className="small muted">Ancora nessun annuncio.</p>
              ) : (
                <SourceBars sources={d.bySource} />
              )}
            </section>

            <section className="card">
              <h2>Candidature</h2>
              <ul className="app-summary">
                {Object.entries(APPLICATION_STATUS).map(([k, label]) => (
                  <li key={k} className={`status-${k.toLowerCase()}`}>
                    <span className="chip chip-status">{label}</span>
                    <strong>{d.applications[k] ?? 0}</strong>
                  </li>
                ))}
              </ul>
              <Link className="small" to="/applications">
                Apri le candidature →
              </Link>
            </section>

            <section className="card">
              <h2>Ultime esecuzioni</h2>
              {d.recentRuns.length === 0 ? (
                <p className="small muted">Nessuna esecuzione.</p>
              ) : (
                <ul className="run-mini">
                  {d.recentRuns.map((r) => (
                    <li key={r.id}>
                      <Link to={`/robots/${r.robotId}/activity`}>{r.robotName}</Link>
                      <span className={`run-status ${r.status.toLowerCase()}`}>{RUN_STATUS[r.status] ?? r.status}</span>
                      <span className="small muted">
                        {formatDateTime(r.startedAt)}
                        {r.adsNew > 0 && ` · ${r.adsNew} nuovi`}
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          </div>
        </>
      )}
    </>
  );
}

function Stat({ label, value, to }) {
  return (
    <Link className="stat-tile" to={to}>
      <span className="stat-value">{value}</span>
      <span className="stat-label">{label}</span>
    </Link>
  );
}

/** Colonne verticali, una sola serie: nessuna legenda, valore al passaggio del mouse e per i lettori di schermo. */
function DayBars({ days }) {
  const max = Math.max(1, ...days.map((x) => x.count));
  const fmt = (iso) => new Date(iso + 'T00:00:00').toLocaleDateString('it-IT', { day: 'numeric', month: 'short' });
  return (
    <figure className="day-chart" aria-label="Annunci trovati per giorno">
      <div className="day-bars">
        {days.map((x) => (
          <div key={x.date} className="day-col" tabIndex={0} aria-label={`${fmt(x.date)}: ${x.count} annunci`}>
            <span className="bar-tip">
              {fmt(x.date)}: <strong>{x.count}</strong>
            </span>
            <span className="day-bar" style={{ height: x.count ? `${Math.max(2, (x.count / max) * 100)}%` : 0 }} />
          </div>
        ))}
      </div>
      <div className="day-axis small muted">
        <span>{fmt(days[0].date)}</span>
        <span>{fmt(days[days.length - 1].date)}</span>
      </div>
      <table className="sr-only">
        <tbody>
          {days.map((x) => (
            <tr key={x.date}>
              <td>{x.date}</td>
              <td>{x.count}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </figure>
  );
}

/** Barre orizzontali con etichetta e valore scritti: il colore non porta informazione. */
function SourceBars({ sources }) {
  const max = Math.max(1, ...sources.map((s) => s.count));
  return (
    <ul className="source-bars">
      {sources.map((s) => (
        <li key={s.code}>
          <span className="source-name">{s.name}</span>
          <span className="source-track">
            <span className="source-bar" style={{ width: `${(s.count / max) * 100}%` }} />
          </span>
          <span className="source-value">{s.count}</span>
        </li>
      ))}
    </ul>
  );
}
