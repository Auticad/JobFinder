import { useEffect, useState } from 'react';
import { levelLabel } from '../trainingUtils.js';
import { answeredCount, canEvaluate, charState, formatClock, MAX_CHARS, remainingSeconds, SIM_TEXT } from '../simulationUtils.js';

/**
 * Una domanda alla volta, senza suggerimenti e senza tornare indietro, come a un colloquio. Il timer è facoltativo e non
 * blocca nulla: serve ad abituarsi ai tempi. Il testo resta nel browser fino alla richiesta di valutazione.
 */
export default function SimulationRun({ session, topicTitle, busy, onChange, onFinish, onStop }) {
  const t = SIM_TEXT[session.lang];
  const q = session.questions[session.index];
  const last = session.index === session.questions.length - 1;
  const text = session.texts[session.index];
  const state = charState(text);

  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!session.timerSec) return undefined;
    const id = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [session.timerSec, session.index]);
  const left = remainingSeconds(session.startedAt, session.timerSec, now);

  function setText(value) {
    const texts = session.texts.slice();
    texts[session.index] = value;
    onChange({ ...session, texts });
  }

  function go(clear) {
    const texts = session.texts.slice();
    if (clear) texts[session.index] = '';
    if (last) {
      onFinish({ ...session, texts });
    } else {
      onChange({ ...session, texts, index: session.index + 1, startedAt: Date.now() });
    }
  }

  const finishDisabled = busy || state.tooLong || (last && !canEvaluate(session.texts));

  return (
    <section className="card sim-run" aria-label={`${t.question} ${session.index + 1} ${t.of} ${session.questions.length}`}>
      <div className="sim-progress" role="progressbar" aria-valuemin={1} aria-valuemax={session.questions.length} aria-valuenow={session.index + 1}>
        <span style={{ width: `${((session.index + 1) / session.questions.length) * 100}%` }} />
      </div>
      <header className="training-card-head">
        <strong>{t.question} {session.index + 1} {t.of} {session.questions.length}</strong>
        <span className={`chip training-level-${q.level}`}>{levelLabel(q.level, session.lang)}</span>
        <span className="small muted">{q.kind === 'hr' ? t.hr : topicTitle.get(q.topic) ?? q.topic}</span>
        {left !== null && (
          <span className={`sim-clock${left <= 0 ? ' sim-clock-over' : ''}`} role="timer" aria-label="Timer">⏱ {formatClock(left)}</span>
        )}
      </header>
      <h2 className="training-question">{q.text}</h2>
      {left !== null && left <= 0 && <p className="small sim-timeup" role="status">{t.timeUp}</p>}
      <textarea
        value={text}
        rows={8}
        maxLength={MAX_CHARS + 200}
        placeholder={t.placeholder}
        aria-label={t.placeholder}
        disabled={busy}
        onChange={(e) => setText(e.target.value)}
      />
      <div className="training-review-row">
        <span className={`small ${state.tooLong ? 'training-over' : 'muted'}`}>
          {state.chars} / {MAX_CHARS}{state.tooShort ? ` · ${t.short}` : ''}
        </span>
        <span className="training-spacer" />
        <button type="button" className="secondary small" disabled={busy} onClick={() => go(true)}>{t.skip}</button>
        <button type="button" className="primary small" disabled={finishDisabled} onClick={() => go(false)}>
          {last ? t.finish : t.next}
        </button>
      </div>
      {last && answeredCount(session.texts) === 0 && (
        <p className="small muted">{session.lang === 'en' ? 'Answer at least one question to get the review.' : 'Rispondi ad almeno una domanda per ottenere la valutazione.'}</p>
      )}
      <p className="small muted">
        <button type="button" className="link-button small" disabled={busy} onClick={onStop}>{t.stop}</button>
      </p>
    </section>
  );
}
