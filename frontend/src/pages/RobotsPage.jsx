import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { robotsApi } from '../api/client.js';
import { CONTRACT_TYPES, FREQUENCIES, RUN_STATUS, formatDateTime, locationLabel } from '../labels.js';
import useRunPolling from '../hooks/useRunPolling.js';

export default function RobotsPage() {
  const navigate = useNavigate();
  const [robots, setRobots] = useState(null);
  const [error, setError] = useState('');
  const [busyId, setBusyId] = useState(null);
  const [notice, setNotice] = useState('');

  const refreshRobot = async (id) => {
    const updated = await robotsApi.get(id);
    setRobots((list) => list?.map((x) => (x.id === id ? updated : x)));
  };

  const watchRun = useRunPolling(async (robotId, run) => {
    await refreshRobot(robotId).catch(() => {});
    const robot = robots?.find((r) => r.id === robotId);
    const prefix = robot ? `"${robot.name}": ` : '';
    setNotice(
      run.status === 'SKIPPED'
        ? `${prefix}nessuna fonte eseguibile: controlla le fonti scelte e le chiavi API (dettagli in Attività).`
        : `${prefix}esecuzione ${RUN_STATUS[run.status].toLowerCase()}, ${run.adsFound} annunci trovati, ${run.adsNew} nuovi.`
    );
  });

  useEffect(() => {
    robotsApi
      .list()
      .then((list) => {
        setRobots(list);
        list.filter((r) => r.lastRun?.status === 'RUNNING').forEach((r) => watchRun(r.id, r.lastRun.id));
      })
      .catch((e) => setError(e.message));
  }, [watchRun]);

  const runNow = (r) =>
    run(r.id, async () => {
      setNotice('');
      const started = await robotsApi.run(r.id);
      setRobots((list) =>
        list.map((x) =>
          x.id === r.id ? { ...x, lastRun: { id: started.id, status: 'RUNNING', startedAt: started.startedAt } } : x
        )
      );
      watchRun(r.id, started.id);
    });

  async function run(id, action) {
    setBusyId(id);
    setError('');
    try {
      await action();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusyId(null);
    }
  }

  const toggle = (r) =>
    run(r.id, async () => {
      const updated = await robotsApi.setActive(r.id, !r.active);
      setRobots((list) => list.map((x) => (x.id === r.id ? updated : x)));
    });

  const duplicate = (r) =>
    run(r.id, async () => {
      const copy = await robotsApi.duplicate(r.id);
      setRobots((list) => [copy, ...list]);
    });

  const remove = (r) => {
    if (!window.confirm(`Eliminare il robot "${r.name}"? L'operazione non si può annullare.`)) return;
    run(r.id, async () => {
      await robotsApi.remove(r.id);
      setRobots((list) => list.filter((x) => x.id !== r.id));
    });
  };

  return (
    <>
      <header className="page-header">
        <div>
          <h1>I miei robot</h1>
          <p className="muted">Ogni robot cerca annunci per una posizione. Crea un robot per ogni ricerca.</p>
        </div>
        <Link className="button primary" to="/robots/new">
          + Nuovo robot
        </Link>
      </header>

      {error && <div className="alert">{error}</div>}
      {notice && <div className="notice">{notice}</div>}

      {robots === null && !error && <p className="muted">Caricamento…</p>}

      {robots?.length === 0 && (
        <div className="empty-state">
          <div className="empty-icon" aria-hidden>🤖</div>
          <h2>Non hai ancora creato robot</h2>
          <p className="muted">Un robot cerca annunci per te, ad esempio "Java Developer a Milano".</p>
          <Link className="button primary" to="/robots/new">
            Crea il tuo primo robot
          </Link>
        </div>
      )}

      <div className="robot-grid">
        {robots?.map((r) => (
          <article key={r.id} className={`robot-card ${r.active ? '' : 'paused'}`}>
            <div className="robot-card-head">
              <h3>
                <Link to={`/robots/${r.id}`}>{r.name}</Link>
              </h3>
              <span className={`status ${r.active ? 'on' : 'off'}`}>{r.active ? 'Attivo' : 'In pausa'}</span>
            </div>
            <p className="robot-keywords">“{r.keywords}”</p>
            {r.excludedKeywords && <p className="small muted">Esclude: {r.excludedKeywords}</p>}
            <dl className="robot-meta">
              <dt>Dove</dt>
              <dd>{locationLabel(r)}</dd>
              {r.contractType && (
                <>
                  <dt>Contratto</dt>
                  <dd>{CONTRACT_TYPES[r.contractType]}</dd>
                </>
              )}
              <dt>Frequenza</dt>
              <dd>{FREQUENCIES[r.frequency]}</dd>
              <dt>Fonti</dt>
              <dd>
                {r.sources.length ? r.sources.map((s) => <span key={s} className="chip">{s}</span>) : '—'}
                {r.sites.length > 0 && <span className="chip chip-site">{r.sites.length === 1 ? '1 sito' : `${r.sites.length} siti`}</span>}
              </dd>
              <dt>Ultima esecuzione</dt>
              <dd>
                {r.lastRun ? (
                  <>
                    <span className={`run-status ${r.lastRun.status.toLowerCase()}`}>{RUN_STATUS[r.lastRun.status]}</span>
                    {r.lastRun.status !== 'RUNNING' && <span>{formatDateTime(r.lastRun.finishedAt ?? r.lastRun.startedAt)}</span>}
                  </>
                ) : (
                  'Mai eseguito'
                )}
              </dd>
              <dt>Annunci</dt>
              <dd>
                <Link to={`/robots/${r.id}/activity`}>{r.adsCount} trovati</Link>
                {r.lastRun?.adsNew > 0 && <span className="chip chip-new">+{r.lastRun.adsNew} nuovi</span>}
              </dd>
            </dl>
            <div className="robot-actions">
              <button
                className="primary small"
                onClick={() => runNow(r)}
                disabled={busyId === r.id || r.lastRun?.status === 'RUNNING'}
              >
                {r.lastRun?.status === 'RUNNING' ? 'In esecuzione…' : 'Esegui ora'}
              </button>
              <button className="secondary small" onClick={() => navigate(`/robots/${r.id}/activity`)}>
                Attività
              </button>
              <button className="secondary small" onClick={() => navigate(`/robots/${r.id}`)} disabled={busyId === r.id}>
                Modifica
              </button>
              <button className="secondary small" onClick={() => toggle(r)} disabled={busyId === r.id}>
                {r.active ? 'Metti in pausa' : 'Riattiva'}
              </button>
              <button className="secondary small" onClick={() => duplicate(r)} disabled={busyId === r.id}>
                Duplica
              </button>
              <button className="danger small" onClick={() => remove(r)} disabled={busyId === r.id}>
                Elimina
              </button>
            </div>
          </article>
        ))}
      </div>
    </>
  );
}
