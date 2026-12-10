import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { robotsApi } from '../api/client.js';
import useRunPolling from '../hooks/useRunPolling.js';
import AdCard from '../components/AdCard.jsx';
import {
  RUN_STATUS,
  SOURCE_LABELS,
  SOURCE_RUN_STATUS,
  formatDateTime,
  formatDuration,
  locationLabel,
} from '../labels.js';

export default function RobotActivityPage() {
  const { id } = useParams();
  const [robot, setRobot] = useState(null);
  const [runs, setRuns] = useState([]);
  const [ads, setAds] = useState([]);
  const [tab, setTab] = useState('ads');
  const [openRun, setOpenRun] = useState(null);
  const [error, setError] = useState('');
  const [starting, setStarting] = useState(false);

  const load = useCallback(async () => {
    const [r, rs, a] = await Promise.all([robotsApi.get(id), robotsApi.runs(id), robotsApi.ads(id, 100)]);
    setRobot(r);
    setRuns(rs);
    setAds(a);
    return rs;
  }, [id]);

  const watchRun = useRunPolling(() => {
    load().catch((e) => setError(e.message));
  });

  useEffect(() => {
    load()
      .then((rs) => rs.filter((x) => x.status === 'RUNNING').forEach((x) => watchRun(id, x.id)))
      .catch((e) => setError(e.message));
  }, [id, load, watchRun]);

  async function runNow() {
    setError('');
    setStarting(true);
    try {
      const run = await robotsApi.run(id);
      setRuns((list) => [run, ...list]);
      setOpenRun(run.id);
      setTab('runs');
      watchRun(id, run.id);
    } catch (e) {
      setError(e.message);
    } finally {
      setStarting(false);
    }
  }

  if (!robot) {
    return error ? <div className="alert">{error}</div> : <p className="muted">Caricamento…</p>;
  }

  const running = runs.some((r) => r.status === 'RUNNING');

  return (
    <>
      <header className="page-header">
        <div>
          <Link to="/robots" className="back-link">
            ← I miei robot
          </Link>
          <h1>{robot.name}</h1>
          <p className="muted">
            “{robot.keywords}” · {locationLabel(robot)} · {robot.active ? 'attivo' : 'in pausa'}
          </p>
        </div>
        <div className="header-actions">
          <Link className="button secondary" to={`/robots/${id}`}>
            Modifica
          </Link>
          <button className="primary" onClick={runNow} disabled={starting || running}>
            {running ? 'In esecuzione…' : 'Esegui ora'}
          </button>
        </div>
      </header>

      {error && <div className="alert">{error}</div>}

      <div className="tabs" role="tablist">
        <button role="tab" className={tab === 'ads' ? 'active' : ''} onClick={() => setTab('ads')}>
          Annunci trovati <span className="tab-count">{robot.adsCount}</span>
        </button>
        <button role="tab" className={tab === 'runs' ? 'active' : ''} onClick={() => setTab('runs')}>
          Storico esecuzioni <span className="tab-count">{runs.length}</span>
        </button>
      </div>

      {tab === 'ads' && (
        <section>
          {ads.length === 0 ? (
            <div className="empty-state">
              <div className="empty-icon" aria-hidden>📭</div>
              <h2>Nessun annuncio ancora</h2>
              <p className="muted">Premi "Esegui ora" per far partire il robot.</p>
            </div>
          ) : (
            <>
              <p className="muted small">
                Gli ultimi {ads.length} annunci trovati da questo robot.{' '}
                <Link to={`/?robotId=${id}`}>Cerca e filtra tra tutti i suoi annunci →</Link>
              </p>
              <ul className="ad-list">
                {ads.map((a) => (
                  <AdCard key={a.id} ad={a} linkState={{ from: `/robots/${id}/activity` }} />
                ))}
              </ul>
            </>
          )}
        </section>
      )}

      {tab === 'runs' && (
        <section className="card no-pad">
          {runs.length === 0 ? (
            <p className="muted pad">Il robot non è ancora stato eseguito.</p>
          ) : (
            <table className="table">
              <thead>
                <tr>
                  <th>Avvio</th>
                  <th>Tipo</th>
                  <th>Esito</th>
                  <th className="num">Trovati</th>
                  <th className="num">Nuovi</th>
                  <th>Durata</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {runs.map((r) => (
                  <RunRow key={r.id} run={r} open={openRun === r.id} onToggle={() => setOpenRun(openRun === r.id ? null : r.id)} />
                ))}
              </tbody>
            </table>
          )}
        </section>
      )}
    </>
  );
}

function RunRow({ run, open, onToggle }) {
  const duration =
    run.finishedAt && run.startedAt ? new Date(run.finishedAt) - new Date(run.startedAt) : null;
  return (
    <>
      <tr className={open ? 'open' : ''}>
        <td>{formatDateTime(run.startedAt)}</td>
        <td>{run.trigger === 'MANUAL' ? 'Manuale' : 'Automatica'}</td>
        <td>
          <span className={`run-status ${run.status.toLowerCase()}`}>{RUN_STATUS[run.status]}</span>
          {run.message && <div className="small muted">{run.message}</div>}
        </td>
        <td className="num">{run.status === 'RUNNING' ? '…' : run.adsFound}</td>
        <td className="num">{run.status === 'RUNNING' ? '…' : run.adsNew}</td>
        <td>{run.status === 'RUNNING' ? '…' : formatDuration(duration)}</td>
        <td>
          {run.sources.length > 0 && (
            <button className="link-button" onClick={onToggle}>
              {open ? 'Nascondi' : 'Dettagli'}
            </button>
          )}
        </td>
      </tr>
      {open && run.sources.length > 0 && (
        <tr className="run-details">
          <td colSpan={7}>
            <table className="table inner">
              <thead>
                <tr>
                  <th>Fonte</th>
                  <th>Esito</th>
                  <th className="num">Letti</th>
                  <th className="num">Pertinenti</th>
                  <th className="num">Nuovi</th>
                  <th>Durata</th>
                  <th>Note</th>
                </tr>
              </thead>
              <tbody>
                {run.sources.map((s) => (
                  <tr key={s.sourceCode}>
                    <td>{SOURCE_LABELS[s.sourceCode] ?? s.sourceCode}</td>
                    <td>
                      <span className={`run-status src-${s.status.toLowerCase()}`}>{SOURCE_RUN_STATUS[s.status]}</span>
                    </td>
                    <td className="num">{s.fetched}</td>
                    <td className="num">{s.matched}</td>
                    <td className="num">{s.newAds}</td>
                    <td>{formatDuration(s.durationMs)}</td>
                    <td className="small muted">{s.message ?? ''}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </td>
        </tr>
      )}
    </>
  );
}
