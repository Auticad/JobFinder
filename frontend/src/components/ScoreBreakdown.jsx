import { formatPoints, scoreBasis, scoreTone } from '../rankUtils.js';

/** Il numero del punteggio, colorato; "–" se non è calcolabile. */
export function ScoreBadge({ score }) {
  if (!score) return null;
  const tone = scoreTone(score.score);
  return (
    <span
      className={`score-badge score-${tone}`}
      title={score.score == null ? 'Punteggio non calcolabile' : `Punteggio ${score.score} su 100`}
      aria-label={score.score == null ? 'Punteggio non calcolabile' : `Punteggio ${score.score} su 100`}
    >
      {score.score ?? '–'}
    </span>
  );
}

/** Da cosa deriva il punteggio: per ogni criterio, il peso, i punti e che cosa è stato trovato. Testo semplice. */
export default function ScoreBreakdown({ score }) {
  if (!score) return null;
  return (
    <div className="score-breakdown">
      <p className="small muted">{scoreBasis(score)}</p>
      <ul className="score-list">
        {score.components.map((c) => (
          <li key={c.criterion} className={`score-row ${c.value == null ? 'score-na' : ''}`}>
            <div className="score-row-head">
              <strong>{c.label}</strong>
              <span className="tag">peso {c.weight}</span>
              <span className="score-points">{c.value == null ? 'Non valutabile' : `${formatPoints(c.points)} punti`}</span>
            </div>
            {c.value != null && (
              <div className="score-bar" aria-hidden>
                <span style={{ width: `${Math.round(c.value * 100)}%` }} />
              </div>
            )}
            <div className="small muted">{c.evidence}</div>
          </li>
        ))}
      </ul>
    </div>
  );
}
