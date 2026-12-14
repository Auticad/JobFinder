import { Link } from 'react-router-dom';
import { APPLICATION_STATUS, formatDate } from '../labels.js';
import ScoreBreakdown, { ScoreBadge } from './ScoreBreakdown.jsx';

/**
 * Scheda di un annuncio, usata nella ricerca e nell'attività del robot.
 * Con onState la scheda mostra le azioni personali (Salva, Scarta, Ripristina):
 * onState(ad, patch) invia la modifica al server e aggiorna l'elenco.
 * Con score (ordinamento per punteggio) la scheda mostra il punteggio e da cosa deriva.
 */
export default function AdCard({ ad, showRobots = false, linkState, onState, score }) {
  const status = ad.applicationStatus;
  return (
    <li className={`ad-card ${ad.dismissed ? 'dismissed' : ''}`}>
      <div className="ad-head">
        <h3>
          {score && <ScoreBadge score={score} />}
          <Link to={`/ads/${ad.id}`} state={linkState}>
            {ad.title}
          </Link>
          {ad.isNew && <span className="chip chip-new">Nuovo</span>}
          {status && <span className={`chip chip-status status-${status.toLowerCase()}`}>{APPLICATION_STATUS[status]}</span>}
          {ad.note && (
            <span className="note-icon" title={ad.note} aria-label="Ha una nota">
              📝
            </span>
          )}
        </h3>
        <span className="chip">{ad.sourceName}</span>
      </div>
      <div className="ad-meta">
        {ad.company && <span>🏢 {ad.company}</span>}
        {ad.location && <span>📍 {ad.location}</span>}
        {ad.remote && <span className="chip chip-site">Da remoto</span>}
        {ad.salaryText && <span>💶 {ad.salaryText}</span>}
        <span className="muted">Pubblicato {formatDate(ad.publishedAt ?? ad.firstFoundAt ?? ad.foundAt)}</span>
      </div>
      {score && (
        <details className="score-details">
          <summary>Da cosa deriva il punteggio</summary>
          <ScoreBreakdown score={score} />
        </details>
      )}
      {ad.excerpt && <p className="ad-excerpt">{ad.excerpt}</p>}
      <div className="ad-foot">
        <a
          className="ad-link"
          href={ad.url}
          target="_blank"
          rel="noopener noreferrer"
          onClick={() => onState && ad.isNew && onState(ad, { seen: true })}
        >
          Vai all'annuncio su {ad.sourceName} ↗
        </a>
        {showRobots && ad.robots?.length > 0 && (
          <span className="small muted">🤖 {ad.robots.map((r) => r.name).join(', ')}</span>
        )}
        {onState && (
          <span className="ad-actions">
            {ad.dismissed ? (
              <button className="secondary small" onClick={() => onState(ad, { dismissed: false })}>
                Ripristina
              </button>
            ) : (
              <>
                <button
                  className={`small ${ad.saved ? 'primary' : 'secondary'}`}
                  aria-pressed={ad.saved}
                  onClick={() => onState(ad, { saved: !ad.saved })}
                >
                  {ad.saved ? '★ Salvato' : '☆ Salva'}
                </button>
                {!status && (
                  <>
                    <button
                      className="secondary small"
                      onClick={() => onState(ad, { applicationStatus: 'APPLIED' })}
                      title="Aggiungi alle Candidature (poi puoi cambiare lo stato dal dettaglio o dalla pagina Candidature)"
                    >
                      ✓ Mi sono candidato
                    </button>
                    <button className="secondary small" onClick={() => onState(ad, { dismissed: true })} title="Non mostrarlo più">
                      Scarta
                    </button>
                  </>
                )}
              </>
            )}
          </span>
        )}
      </div>
    </li>
  );
}
