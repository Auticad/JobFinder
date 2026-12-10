import { useEffect, useState } from 'react';
import { evaluationsApi } from '../api/client.js';
import ReadabilityChecks from './ReadabilityChecks.jsx';

/** Controlli di leggibilità del CV corrente: li fa il portale, senza IA e senza inviare nulla all'esterno. */
export default function CvReadabilityBox({ cvId }) {
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);
  const [open, setOpen] = useState(false);

  useEffect(() => {
    setData(null);
    setError(null);
    if (!open || !cvId) return;
    evaluationsApi.readability().then(setData).catch((e) => setError(e.message));
  }, [open, cvId]);

  return (
    <div className="draft-box" aria-live="polite">
      <h3>Leggibilità del CV corrente</h3>
      <p className="small muted">
        Controlli fatti dal portale sul testo che si riesce a estrarre dal file, senza IA e senza inviare nulla all'esterno. Non sono un punteggio ATS:
        ogni ATS legge i file a modo suo e il suo funzionamento non è pubblico.
      </p>
      {!open && (
        <button type="button" className="secondary small" onClick={() => setOpen(true)}>Controlla il CV</button>
      )}
      {open && error && <div className="alert" role="alert">{error}</div>}
      {open && !error && !data && <p className="muted small">Controllo in corso…</p>}
      {data && (
        <>
          <p className="small muted">File controllato: {data.filename}</p>
          <ReadabilityChecks report={data.report} />
        </>
      )}
    </div>
  );
}
