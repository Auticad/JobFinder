import { useEffect, useState } from 'react';
import { Link, useLocation, useParams } from 'react-router-dom';
import { adsApi } from '../api/client.js';
import ScoreBreakdown, { ScoreBadge } from '../components/ScoreBreakdown.jsx';
import { APPLICATION_STATUS, formatDate, formatDateTime } from '../labels.js';

export default function AdDetailPage() {
  const { id } = useParams();
  const location = useLocation();
  const backTo = location.state?.from ?? '/';
  const [ad, setAd] = useState(null);
  const [error, setError] = useState('');

  const [wasNew, setWasNew] = useState(false);

  useEffect(() => {
    adsApi
      .get(id)
      .then((a) => {
        setAd(a);
        // aprire il dettaglio vale come "visto"; l'etichetta Nuovo resta visibile fino all'uscita
        if (a.isNew) {
          setWasNew(true);
          adsApi.updateState(a.id, { seen: true }).catch(() => {});
        }
      })
      .catch((e) => setError(e.message));
  }, [id]);

  if (error) {
    return (
      <>
        <Link to={backTo} className="back-link">
          ← Torna agli annunci
        </Link>
        <div className="alert">{error}</div>
      </>
    );
  }
  if (!ad) return <p className="muted">Caricamento…</p>;

  return (
    <>
      <header className="page-header">
        <div>
          <Link to={backTo} className="back-link">
            ← Torna agli annunci
          </Link>
          <h1>
            {ad.title} {wasNew && <span className="chip chip-new">Nuovo</span>}
          </h1>
          <p className="muted">
            {[ad.company, ad.location].filter(Boolean).join(' · ')}
            {ad.remote && ' · da remoto'}
          </p>
        </div>
        <div className="header-side">
          <Link className="button secondary" to={`/letters?ad=${ad.id}`}>
            ✉ Scrivi la lettera
          </Link>
          <Link className="button secondary" to={`/cv-versions?ad=${ad.id}`}>
            📝 Adatta il CV
          </Link>
          <Link className="button secondary" to={`/evaluations?ad=${ad.id}`}>
            🎯 Valuta il CV
          </Link>
          <a className="button primary" href={ad.url} target="_blank" rel="noopener noreferrer">
            Vai all'annuncio ↗
          </a>
        </div>
      </header>

      <AdTracking ad={ad} onChange={setAd} />

      <ScoreSection adId={ad.id} />

      <div className="detail-grid">
        <section className="card">
          <h2>Descrizione</h2>
          {ad.excerpt ? <p className="detail-text">{ad.excerpt}</p> : <p className="muted">Nessuna descrizione.</p>}
          <p className="small muted">
            Qui c'è solo un estratto: la descrizione completa e la candidatura sono sulla pagina originale su{' '}
            <a href={ad.url} target="_blank" rel="noopener noreferrer">
              {ad.sourceName}
            </a>
            .
          </p>
        </section>

        <aside className="card">
          <h2>Dettagli</h2>
          <dl className="robot-meta detail-meta">
            <dt>Fonte</dt>
            <dd>{ad.sourceName}</dd>
            {ad.company && (
              <>
                <dt>Azienda</dt>
                <dd>{ad.company}</dd>
              </>
            )}
            {ad.location && (
              <>
                <dt>Località</dt>
                <dd>{ad.location}</dd>
              </>
            )}
            <dt>Remoto</dt>
            <dd>{ad.remote ? 'Sì' : 'No'}</dd>
            {ad.contractText && (
              <>
                <dt>Contratto</dt>
                <dd>{ad.contractText}</dd>
              </>
            )}
            {ad.salaryText && (
              <>
                <dt>Stipendio</dt>
                <dd>{ad.salaryText}</dd>
              </>
            )}
            <dt>Pubblicato</dt>
            <dd>{formatDate(ad.publishedAt)}</dd>
            <dt>Trovato il</dt>
            <dd>{formatDateTime(ad.firstFoundAt)}</dd>
            <dt>Trovato da</dt>
            <dd>
              {ad.robots.map((r) => (
                <Link key={r.id} to={`/robots/${r.id}/activity`} className="chip">
                  {r.name}
                </Link>
              ))}
            </dd>
          </dl>
        </aside>
      </div>
    </>
  );
}

/** Punteggio personale dell'annuncio e da cosa deriva (si ricalcola a ogni apertura). */
function ScoreSection({ adId }) {
  const [score, setScore] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    setScore(null);
    setError('');
    adsApi.score(adId).then(setScore).catch((e) => setError(e.message));
  }, [adId]);

  return (
    <section className="card score-section">
      <h2>
        Punteggio personale {score && <ScoreBadge score={score} />}
      </h2>
      {error && <p className="small muted">Punteggio non disponibile: {error}</p>}
      {!score && !error && <p className="small muted">Calcolo in corso…</p>}
      {score && <ScoreBreakdown score={score} />}
      <p className="small muted">
        Dipende dal tuo profilo e dai pesi scelti in <Link to="/ranking">Classifica</Link>. Non dice quanto è valido l'annuncio.
      </p>
    </section>
  );
}

/** Azioni personali sull'annuncio: salva, scarta, stato della candidatura e nota. */
function AdTracking({ ad, onChange }) {
  const [note, setNote] = useState(ad.note ?? '');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);

  useEffect(() => setNote(ad.note ?? ''), [ad.id, ad.note]);

  const patch = async (p, okText) => {
    setBusy(true);
    setMessage(null);
    try {
      onChange(await adsApi.updateState(ad.id, p));
      if (okText) setMessage({ ok: true, text: okText });
    } catch (e) {
      setMessage({ ok: false, text: e.message });
    } finally {
      setBusy(false);
    }
  };

  const noteChanged = note.trim() !== (ad.note ?? '');

  return (
    <section className="card tracking">
      <div className="tracking-row">
        <div className="tracking-actions">
          {ad.dismissed ? (
            <>
              <span className="chip chip-warn">Scartato</span>
              <button className="secondary small" disabled={busy} onClick={() => patch({ dismissed: false })}>
                Ripristina
              </button>
            </>
          ) : (
            <>
              <button
                className={`small ${ad.saved ? 'primary' : 'secondary'}`}
                aria-pressed={ad.saved}
                disabled={busy}
                onClick={() => patch({ saved: !ad.saved })}
              >
                {ad.saved ? '★ Salvato' : '☆ Salva'}
              </button>
              {!ad.applicationStatus && (
                <button className="secondary small" disabled={busy} onClick={() => patch({ dismissed: true })}>
                  Scarta
                </button>
              )}
            </>
          )}
        </div>
        <label className="field-inline">
          Candidatura
          <select
            value={ad.applicationStatus ?? ''}
            disabled={busy}
            onChange={(e) => patch({ applicationStatus: e.target.value })}
          >
            <option value="">Nessuna</option>
            {Object.entries(APPLICATION_STATUS).map(([k, v]) => (
              <option key={k} value={k}>
                {v}
              </option>
            ))}
          </select>
        </label>
        {ad.appliedAt && (
          <span className="small muted">
            Candidato il {formatDate(ad.appliedAt)}
            {ad.statusChangedAt && ad.statusChangedAt !== ad.appliedAt && ` · aggiornato il ${formatDate(ad.statusChangedAt)}`}
          </span>
        )}
      </div>

      <form
        className="note-form"
        onSubmit={(e) => {
          e.preventDefault();
          patch({ note: note.trim() }, note.trim() ? 'Nota salvata.' : 'Nota cancellata.');
        }}
      >
        <label htmlFor="ad-note">Note personali</label>
        <textarea
          id="ad-note"
          rows={3}
          maxLength={5000}
          placeholder="Es. contatto HR, data del colloquio, domande da fare…"
          value={note}
          onChange={(e) => setNote(e.target.value)}
        />
        <button className="primary small" type="submit" disabled={busy || !noteChanged}>
          Salva nota
        </button>
      </form>
      {message && <div className={`test-result ${message.ok ? 'ok' : 'ko'}`}>{message.text}</div>}
    </section>
  );
}
