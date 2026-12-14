import { useState } from 'react';
import { Link } from 'react-router-dom';
import { interviewApi } from '../api/client.js';
import { levelLabel } from '../trainingUtils.js';
import { barPercent, decimal, SIM_TEXT, verdictClass, weakQuestionIds } from '../simulationUtils.js';

/** Esito di una simulazione: media e medie per argomento le calcola il programma; i giudizi a parole sono dell'IA e sono pareri. */
export default function SimulationResult({ result, questions, lang, topicTitle, onNew }) {
  const t = SIM_TEXT[lang];
  const byId = new Map(questions.map((q) => [q.id, q]));
  const weak = weakQuestionIds(result);
  const [marking, setMarking] = useState(false);
  const [marked, setMarked] = useState(null);
  const [error, setError] = useState('');

  async function markWeak() {
    setMarking(true);
    setError('');
    try {
      for (const id of weak) await interviewApi.mark(id, 'REVIEW');
      setMarked(weak.length);
    } catch (e) {
      setError(e.message);
    } finally {
      setMarking(false);
    }
  }

  const s = result.summary;
  return (
    <div className="sim-result">
      <section className={`training-verdict ${verdictClass(result.verdict)}`} role="status">
        <h2 className="sim-score">
          {t.average}: <strong>{decimal(result.average, lang)}/10</strong> · {t.verdict[result.verdict]}
        </h2>
        <p className="small">
          {result.total} {lang === 'en' ? 'questions' : 'domande'} · {t.answered}: {result.evaluated} · {t.skipped}: {result.skipped}
          {result.evaluated + result.skipped < result.total ? ` · ${t.notEvaluated}: ${result.total - result.evaluated - result.skipped}` : ''}
        </p>
        <p className="small muted">
          {lang === 'en'
            ? 'The average counts skipped questions as 0 and is computed by the portal. The comments are an AI opinion: use them as a guide, not as a measure.'
            : 'La media conta le domande saltate come 0 e la calcola il portale. I commenti sono un parere dell\'IA: usali come guida, non come misura.'}
          {result.cached ? (lang === 'en' ? ' Same answers as a previous review: no quota used.' : ' Stesse risposte di una valutazione già fatta: nessuna quota usata.') : ''}
        </p>
      </section>

      {s && (s.strengths.length > 0 || s.weaknesses.length > 0 || s.advice) && (
        <section className="card sim-summary">
          <List title={t.strengths} items={s.strengths} />
          <List title={t.weaknesses} items={s.weaknesses} />
          {s.advice && <p className="small"><strong>{t.advice}:</strong> {s.advice}</p>}
        </section>
      )}

      <section className="card" aria-label={t.topics}>
        <h3>{t.topics}</h3>
        <ul className="sim-topics">
          {result.topics.map((x) => (
            <li key={x.topic}>
              <span className="sim-topic-name">{x.kind === 'hr' ? t.hr : topicTitle.get(x.topic) ?? x.topic}</span>
              <span className="sim-topic-bar" role="img" aria-label={`${decimal(x.average, lang)}/10`}>
                <span className={x.average >= 8 ? 'sim-bar-strong' : x.average >= 5 ? 'sim-bar-partial' : 'sim-bar-weak'} style={{ width: `${barPercent(x.average)}%` }} />
              </span>
              <span className="small">{decimal(x.average, lang)} <span className="muted">({x.count})</span></span>
            </li>
          ))}
        </ul>
      </section>

      <section className="card" aria-label={t.details}>
        <h3>{t.details}</h3>
        <div className="training-list">
          {result.items.map((it) => {
            const q = byId.get(it.questionId);
            return (
              <article key={it.position} className={`training-card sim-item ${it.evaluated ? `sim-item-${it.verdict.toLowerCase()}` : ''}`}>
                <header className="training-card-head">
                  <strong>{it.position}.</strong>
                  <span className={`chip training-level-${it.level}`}>{levelLabel(it.level, lang)}</span>
                  <span className="small muted">{it.kind === 'hr' ? t.hr : topicTitle.get(it.topic) ?? it.topic}</span>
                  <span className="training-count small">
                    {it.skipped ? t.skippedItem : it.evaluated ? <strong>{it.score}/10 · {t.verdict[it.verdict]}</strong> : t.notEvaluated}
                  </span>
                </header>
                <p className="training-question">{q?.text ?? it.questionId}</p>
                <List title={t.covered} items={it.covered} />
                <List title={t.missing} items={it.missing} />
                <List title={t.mistakes} items={it.mistakes} />
                {it.advice && <p className="small"><strong>{t.tip}:</strong> {it.advice}</p>}
              </article>
            );
          })}
        </div>
      </section>

      {error && <div className="alert" role="alert">{error}</div>}
      <div className="training-actions sim-actions">
        <button type="button" className="primary" onClick={onNew}>{lang === 'en' ? 'New simulation' : 'Nuova simulazione'}</button>
        {weak.length > 0 && marked === null && (
          <button type="button" className="secondary" disabled={marking} onClick={markWeak}>
            {lang === 'en' ? `Mark ${weak.length} weak questions as "To review"` : `Segna ${weak.length} domande deboli come «Da ripassare»`}
          </button>
        )}
        {marked !== null && (
          <span className="small" role="status">
            {lang === 'en' ? `${marked} questions marked.` : `${marked} domande segnate.`} <Link to="/training">{lang === 'en' ? 'Go to training' : 'Vai all\'allenamento'}</Link>
          </span>
        )}
      </div>
    </div>
  );
}

function List({ title, items }) {
  if (!items || items.length === 0) return null;
  return (
    <div className="training-review-list">
      <strong className="small">{title}</strong>
      <ul>{items.map((x, i) => <li key={i}>{x}</li>)}</ul>
    </div>
  );
}
