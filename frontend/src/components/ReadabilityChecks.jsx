import { CHECK_STATUS, readabilityLine } from '../evalUtils.js';

/** Elenco dei controlli di leggibilità: ogni riga dice cosa è stato visto e, se serve, cosa fare. L'esito è scritto a parole, non solo a colori. */
export default function ReadabilityChecks({ report }) {
  if (!report) return null;
  return (
    <div className="read-checks">
      <p className="small"><strong>{readabilityLine(report)}</strong></p>
      <ul className="check-list">
        {report.checks.map((c) => (
          <li key={c.id} className={`check check-${c.status.toLowerCase()}`}>
            <span className="check-status">{CHECK_STATUS[c.status] ?? c.status}</span>
            <div>
              <strong>{c.label}</strong>
              <div className="small">{c.evidence}</div>
              {c.advice && <div className="small muted">{c.advice}</div>}
            </div>
          </li>
        ))}
      </ul>
    </div>
  );
}
