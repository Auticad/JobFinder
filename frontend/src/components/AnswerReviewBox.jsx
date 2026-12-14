import { useState } from 'react';
import { interviewApi } from '../api/client.js';
import { aiBlockedReason, aiReady } from '../aiUtils.js';
import { ANSWER_MAX_CHARS, answerState, REVIEW_TEXT } from '../trainingUtils.js';

/**
 * Valutazione IA di una risposta scritta. Il testo non viene salvato dal portale e parte verso il servizio di IA solo
 * se l'utente ha dato il consenso e preme il pulsante. Il giudizio è un parere, mai un segno automatico di «Sapevo».
 */
export default function AnswerReviewBox({ question, lang, aiStatus, onUsed }) {
  const t = REVIEW_TEXT[lang === 'en' ? 'en' : 'it'];
  const [open, setOpen] = useState(false);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [result, setResult] = useState(null);

  const ready = aiReady(aiStatus);
  const state = answerState(text);

  async function send() {
    setBusy(true);
    setError('');
    setResult(null);
    try {
      setResult(await interviewApi.review(question.id, lang, text));
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
      onUsed?.();
    }
  }

  if (!open) {
    return (
      <div className="training-review-toggle">
        <button
          type="button"
          className="secondary small"
          disabled={!ready}
          title={ready ? undefined : aiBlockedReason(aiStatus)}
          onClick={() => setOpen(true)}
        >
          🤖 {t.open}
        </button>
        {!ready && aiStatus && <span className="small muted"> {aiBlockedReason(aiStatus)}</span>}
      </div>
    );
  }

  return (
    <div className="training-review" role="group" aria-label={t.open}>
      <textarea
        value={text}
        rows={5}
        maxLength={ANSWER_MAX_CHARS + 200}
        placeholder={t.placeholder}
        onChange={(e) => setText(e.target.value)}
        aria-label={t.placeholder}
        disabled={busy}
      />
      <div className="training-review-row">
        <span className={`small ${state.reason === 'long' ? 'training-over' : 'muted'}`}>
          {state.chars} / {ANSWER_MAX_CHARS}
          {state.reason === 'short' ? ` · ${t.tooShort}` : ''}
        </span>
        <span className="training-spacer" />
        <button type="button" className="primary small" disabled={!state.valid || busy || !ready} onClick={send}>
          {busy ? t.sending : t.send}
        </button>
        <button type="button" className="secondary small" disabled={busy} onClick={() => { setOpen(false); setResult(null); setError(''); }}>
          {t.close}
        </button>
      </div>
      <p className="small muted training-review-note">{t.privacy}</p>
      {error && <div className="alert" role="alert">{error}</div>}
      {result && (
        <div className={`training-verdict training-verdict-${result.verdict.toLowerCase()}`} role="status">
          <p className="training-score">
            {t.score}: <strong>{result.score}/10</strong> · {t.verdict[result.verdict]}
          </p>
          <ReviewList title={t.covered} items={result.covered} />
          <ReviewList title={t.missing} items={result.missing} />
          <ReviewList title={t.mistakes} items={result.mistakes} />
          {result.advice && (
            <p className="small">
              <strong>{t.advice}:</strong> {result.advice}
            </p>
          )}
          <p className="small muted">
            {t.caution}
            {result.cached ? ` ${t.cached}` : ''}
          </p>
          <button type="button" className="link-button small" onClick={() => { setText(''); setResult(null); }}>
            {t.again}
          </button>
        </div>
      )}
    </div>
  );
}

function ReviewList({ title, items }) {
  if (!items || items.length === 0) return null;
  return (
    <div className="training-review-list">
      <strong className="small">{title}</strong>
      <ul>
        {items.map((s, i) => (
          <li key={i}>{s}</li>
        ))}
      </ul>
    </div>
  );
}
