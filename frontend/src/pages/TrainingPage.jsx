import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { interviewApi } from '../api/client.js';
import AiNotice, { useAiStatus } from '../components/AiNotice.jsx';
import AnswerReviewBox from '../components/AnswerReviewBox.jsx';
import { aiBlockedReason, aiReady } from '../aiUtils.js';
import { COLUMN_LABEL, interviewLabel } from '../applicationsUtils.js';
import {
  filterQuestions,
  LEVELS,
  levelLabel,
  preselectedTopics,
  progressMap,
  shuffled,
  summarize,
  summarizeByTopic,
  TEXT,
} from '../trainingUtils.js';

const LANG_KEY = 'jf.training.lang';

function storedLanguage() {
  try {
    const v = window.localStorage.getItem(LANG_KEY);
    return v === 'en' ? 'en' : 'it';
  } catch {
    return 'it';
  }
}

function rememberLanguage(lang) {
  try {
    window.localStorage.setItem(LANG_KEY, lang);
  } catch {
    // l'archivio del browser può essere bloccato: la lingua vale solo per questa visita
  }
}

/**
 * Allenamento ai colloqui: le domande del banco con la risposta nascosta finché non la chiedi.
 * Dopo aver letto la risposta segni «Sapevo» o «Da ripassare»; il progresso resta salvato per te.
 * Con «?ad=ID» (pulsante «Prepara il colloquio» sulla scheda) gli argomenti che l'annuncio richiama sono già scelti.
 */
export default function TrainingPage() {
  const [params] = useSearchParams();
  const adId = params.get('ad');

  const [lang, setLang] = useState(storedLanguage);
  const [kind, setKind] = useState('tech');
  const [topics, setTopics] = useState([]);
  const [questions, setQuestions] = useState(null);
  const [marks, setMarks] = useState(new Map());
  const [error, setError] = useState('');
  const [live, setLive] = useState('');

  const [chosen, setChosen] = useState(() => new Set());
  const [level, setLevel] = useState(0);
  const [status, setStatus] = useState('all');
  const [frozen, setFrozen] = useState(new Map()); // segni usati dal filtro di stato: non cambiano a ogni clic su «Sapevo»
  const [shuffle, setShuffle] = useState(false);
  const [seed, setSeed] = useState(1);
  const [view, setView] = useState('list');
  const [cursor, setCursor] = useState(0);
  const [open, setOpen] = useState(() => new Set());
  const [confirmReset, setConfirmReset] = useState(false);

  const [prep, setPrep] = useState(null);
  const [prepError, setPrepError] = useState('');

  const t = TEXT[lang];
  const { status: aiStatus, error: aiError, refresh: refreshAi, setStatus: setAiStatus } = useAiStatus();

  // Banco, argomenti e progresso
  useEffect(() => {
    let cancelled = false;
    setQuestions(null);
    Promise.all([interviewApi.topics(lang), interviewApi.questions(lang), interviewApi.progress()])
      .then(([tp, qs, pr]) => {
        if (cancelled) return;
        const map = progressMap(pr);
        setTopics(tp);
        setQuestions(qs);
        setMarks(map);
        setFrozen(map);
      })
      .catch((e) => !cancelled && setError(e.message));
    return () => {
      cancelled = true;
    };
  }, [lang]);

  // Preparazione per un annuncio: sceglie da sola gli argomenti che l'annuncio richiama
  useEffect(() => {
    if (!adId) return undefined;
    let cancelled = false;
    interviewApi
      .prepare(adId)
      .then((p) => !cancelled && setPrep(p))
      .catch((e) => !cancelled && setPrepError(e.message));
    return () => {
      cancelled = true;
    };
  }, [adId]);

  const [preselectDone, setPreselectDone] = useState(false);
  useEffect(() => {
    if (!prep || topics.length === 0 || preselectDone) return;
    setChosen(new Set(preselectedTopics(prep.topics, topics)));
    setKind('tech');
    setPreselectDone(true);
  }, [prep, topics, preselectDone]);

  const kindTopics = useMemo(() => topics.filter((x) => x.kind === kind), [topics, kind]);
  const kindQuestions = useMemo(() => (questions ?? []).filter((q) => q.kind === kind), [questions, kind]);
  const topicTitle = useMemo(() => new Map(topics.map((x) => [x.topic, x.title])), [topics]);

  const visible = useMemo(() => {
    const list = filterQuestions(kindQuestions, { topics: kind === 'hr' ? new Set() : chosen, level, status }, frozen);
    return shuffle ? shuffled(list, seed) : list;
  }, [kindQuestions, chosen, level, status, frozen, shuffle, seed, kind]);

  const overall = summarize(kindQuestions, marks);
  const perTopic = useMemo(() => summarizeByTopic(kindTopics, kindQuestions, marks), [kindTopics, kindQuestions, marks]);

  /** Cambia un filtro e aggiorna la fotografia dei segni usata dal filtro di stato. */
  const refilter = useCallback(
    (fn) => {
      fn();
      setFrozen(new Map(marks));
      setCursor(0);
    },
    [marks],
  );

  function changeLang(next) {
    if (next === lang) return;
    rememberLanguage(next);
    setLang(next);
    setOpen(new Set());
  }

  function toggleTopic(topic) {
    refilter(() =>
      setChosen((prev) => {
        const next = new Set(prev);
        if (next.has(topic)) next.delete(topic);
        else next.add(topic);
        return next;
      }),
    );
  }

  function toggleOpen(id) {
    setOpen((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  async function mark(question, next) {
    const before = marks.get(question.id);
    const target = before === next ? 'NONE' : next; // un secondo clic sullo stesso segno lo toglie
    setMarks((prev) => {
      const m = new Map(prev);
      if (target === 'NONE') m.delete(question.id);
      else m.set(question.id, target);
      return m;
    });
    setError('');
    try {
      await interviewApi.mark(question.id, target);
      setLive(target === 'NONE' ? 'Segno tolto' : target === 'KNOWN' ? 'Segnata come saputa' : 'Segnata da ripassare');
    } catch (e) {
      setMarks((prev) => {
        const m = new Map(prev);
        if (before) m.set(question.id, before);
        else m.delete(question.id);
        return m;
      });
      setError(e.message);
    }
  }

  async function resetProgress() {
    setConfirmReset(false);
    setError('');
    const targets = kind === 'hr' || chosen.size === 0 ? kindTopics.map((x) => x.topic) : [...chosen];
    try {
      for (const topic of targets) await interviewApi.reset(topic);
      const pr = await interviewApi.progress();
      const map = progressMap(pr);
      setMarks(map);
      setFrozen(map);
      setLive('Progresso azzerato');
    } catch (e) {
      setError(e.message);
    }
  }

  const current = view === 'cards' ? visible[Math.min(cursor, Math.max(visible.length - 1, 0))] : null;

  function card(q, index) {
    const revealed = open.has(q.id);
    const m = marks.get(q.id);
    return (
      <article key={q.id} className={`training-card${m ? ` training-${m.toLowerCase()}` : ''}`} aria-label={`${q.id}`}>
        <header className="training-card-head">
          <span className="chip">{q.id}</span>
          <span className={`chip training-level-${q.level}`}>{levelLabel(q.level, lang)}</span>
          {kind === 'tech' && <span className="small muted">{topicTitle.get(q.topic) ?? q.topic}</span>}
          {m && <span className={`chip training-mark-${m.toLowerCase()}`}>{m === 'KNOWN' ? t.known : t.review}</span>}
          {view === 'cards' && <span className="small muted training-count">{index + 1} / {visible.length}</span>}
        </header>
        <h3 className="training-question">{q.question}</h3>
        <div className="training-buttons">
          <button type="button" className="secondary small" aria-expanded={revealed} onClick={() => toggleOpen(q.id)}>
            {revealed ? t.hide : t.show}
          </button>
        </div>
        <AnswerReviewBox key={`${q.id}-${lang}`} question={q} lang={lang} aiStatus={aiStatus} onUsed={refreshAi} />
        {revealed && (
          <div className="training-answer" role="region" aria-label={t.answer}>
            <p>{q.answer}</p>
            <div className="training-actions">
              <button type="button" className={`small ${m === 'KNOWN' ? 'primary' : 'secondary'}`} aria-pressed={m === 'KNOWN'} onClick={() => mark(q, 'KNOWN')}>
                ✓ {t.known}
              </button>
              <button type="button" className={`small ${m === 'REVIEW' ? 'primary' : 'secondary'}`} aria-pressed={m === 'REVIEW'} onClick={() => mark(q, 'REVIEW')}>
                ↻ {t.review}
              </button>
            </div>
          </div>
        )}
      </article>
    );
  }

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Allenamento ai colloqui</h1>
          <p className="muted">
            Leggi la domanda, prova a rispondere ad alta voce, poi mostra la risposta e segna «Sapevo» o «Da ripassare». Le risposte sono
            brevi, come a un colloquio: servono a ricordarti i punti da dire, non a imparare a memoria.
          </p>
        </div>
        <div className="training-lang" role="group" aria-label="Lingua">
          <Link className="button secondary small" to="/simulation">
            🎬 {lang === 'en' ? 'Interview simulation' : 'Simulazione di colloquio'}
          </Link>
          <Link className="button secondary small" to={`/training/print?lang=${lang}`} target="_blank" rel="noopener">
            🖨 {lang === 'en' ? 'Printable version' : 'Versione stampabile'}
          </Link>
          {['it', 'en'].map((l) => (
            <button key={l} type="button" className={lang === l ? 'primary small' : 'secondary small'} aria-pressed={lang === l} onClick={() => changeLang(l)}>
              {l === 'it' ? 'Italiano' : 'English'}
            </button>
          ))}
        </div>
      </header>

      <details className="training-ai">
        <summary>
          Valutazione delle risposte con IA:{' '}
          {!aiStatus ? 'verifica in corso' : aiReady(aiStatus) ? 'attiva' : aiBlockedReason(aiStatus)}
        </summary>
        <p className="small muted">
          Sotto ogni domanda puoi scrivere la tua risposta e farla valutare da un'IA, che la confronta con la risposta di riferimento.
          Il testo non viene salvato dal portale. Il giudizio non cambia i segni «Sapevo» e «Da ripassare»: li decidi tu.
        </p>
        <AiNotice status={aiStatus} error={aiError} onChange={setAiStatus} />
      </details>

      {error && <div className="alert" role="alert">{error}</div>}
      {prepError && <div className="alert" role="alert">Preparazione non disponibile: {prepError}</div>}

      {prep && (
        <div className="notice training-prep" role="status">
          <strong>Preparazione: {prep.title}</strong>
          {prep.company ? ` · ${prep.company}` : ''}
          {prep.applicationStatus ? ` · ${COLUMN_LABEL[prep.applicationStatus] ?? prep.applicationStatus}` : ''}
          {prep.interviewAt ? ` · 📅 ${interviewLabel({ interviewAt: prep.interviewAt })}` : ''}
          <div className="small">
            {prep.topics.length > 0 ? (
              <>
                L'annuncio richiama: {prep.topics.map((s) => `${topicTitle.get(s.topic) ?? s.topic} (${s.matched.join(', ')})`).join('; ')}.
                Ho scelto questi argomenti; è un suggerimento basato sulle parole dell'annuncio, non sul suo significato.
              </>
            ) : (
              <>L'annuncio non nomina tecnologie che il banco conosca: ti mostro tutti gli argomenti.</>
            )}{' '}
            <Link to={`/ads/${prep.adId}`}>Rileggi l'annuncio</Link>
          </div>
        </div>
      )}

      <div className="tabs" role="tablist" aria-label="Tipo di domande">
        {['tech', 'hr'].map((k) => (
          <button
            key={k}
            type="button"
            role="tab"
            aria-selected={kind === k}
            className={kind === k ? 'active' : ''}
            onClick={() => refilter(() => setKind(k))}
          >
            {t[k]}
            <span className="tab-count">{(questions ?? []).filter((q) => q.kind === k).length}</span>
          </button>
        ))}
      </div>

      {!questions && !error && <p className="muted">Caricamento…</p>}

      {questions && (
        <>
          <section className="card training-progress" aria-label="Progresso">
            <div className="training-bar" role="img" aria-label={`${overall.known} su ${overall.total} sapute`}>
              <span className="training-bar-known" style={{ width: `${(overall.known / Math.max(overall.total, 1)) * 100}%` }} />
              <span className="training-bar-review" style={{ width: `${(overall.review / Math.max(overall.total, 1)) * 100}%` }} />
            </div>
            <p className="small muted">
              <strong>{overall.known}</strong> {t.knownF.toLowerCase()} · <strong>{overall.review}</strong> {t.reviewF.toLowerCase()} · <strong>{overall.unseen}</strong> {t.new.toLowerCase()} su {overall.total} ({overall.percent}%)
            </p>
            {confirmReset ? (
              <span className="small">
                Azzerare i segni {kind === 'hr' || chosen.size === 0 ? 'di tutte le domande di questo tipo' : 'degli argomenti scelti'}?{' '}
                <button type="button" className="danger small" onClick={resetProgress}>Sì, azzera</button>{' '}
                <button type="button" className="secondary small" onClick={() => setConfirmReset(false)}>No</button>
              </span>
            ) : (
              <button type="button" className="link-button small" onClick={() => setConfirmReset(true)} disabled={overall.known + overall.review === 0}>
                Azzera il progresso
              </button>
            )}
          </section>

          <section className="card training-filters" aria-label="Filtri">
            {kind === 'tech' && (
              <div className="training-group">
                <span className="small muted">{t.topic}</span>
                <div className="training-chips">
                  <button type="button" className={chosen.size === 0 ? 'primary small' : 'secondary small'} aria-pressed={chosen.size === 0} onClick={() => refilter(() => setChosen(new Set()))}>
                    {t.all}
                  </button>
                  {perTopic.map((x) => (
                    <button key={x.topic} type="button" className={chosen.has(x.topic) ? 'primary small' : 'secondary small'} aria-pressed={chosen.has(x.topic)} onClick={() => toggleTopic(x.topic)}>
                      {x.title} <span className="training-chip-count">{x.known}/{x.total}</span>
                    </button>
                  ))}
                </div>
              </div>
            )}
            <div className="training-group">
              <span className="small muted">{t.level}</span>
              <div className="training-chips">
                {[{ value: 0, it: 'Tutti', en: 'All' }, ...LEVELS].map((l) => (
                  <button key={l.value} type="button" className={level === l.value ? 'primary small' : 'secondary small'} aria-pressed={level === l.value} onClick={() => refilter(() => setLevel(l.value))}>
                    {l[lang]}
                  </button>
                ))}
              </div>
            </div>
            <div className="training-group">
              <span className="small muted">{t.state}</span>
              <div className="training-chips">
                {[['all', t.all], ['new', t.new], ['review', t.reviewF], ['known', t.knownF]].map(([value, label]) => (
                  <button key={value} type="button" className={status === value ? 'primary small' : 'secondary small'} aria-pressed={status === value} onClick={() => refilter(() => setStatus(value))}>
                    {label}
                  </button>
                ))}
              </div>
            </div>
            <div className="training-group training-options">
              <label className="switch">
                <input type="checkbox" checked={shuffle} onChange={(e) => refilter(() => setShuffle(e.target.checked))} /> {t.shuffle}
              </label>
              {shuffle && (
                <button type="button" className="secondary small" onClick={() => refilter(() => setSeed((s) => s + 1))}>
                  ↻
                </button>
              )}
              <span className="training-spacer" />
              {['list', 'cards'].map((v) => (
                <button key={v} type="button" className={view === v ? 'primary small' : 'secondary small'} aria-pressed={view === v} onClick={() => { setView(v); setCursor(0); }}>
                  {t[v]}
                </button>
              ))}
            </div>
          </section>

          <div className="kanban-live" role="status" aria-live="polite">{live}</div>

          {visible.length === 0 && <p className="muted">{t.empty}</p>}

          {view === 'list' && <div className="training-list">{visible.map((q, i) => card(q, i))}</div>}

          {view === 'cards' && current && (
            <div className="training-single">
              {card(current, Math.min(cursor, visible.length - 1))}
              <div className="training-actions">
                <button type="button" className="secondary" onClick={() => setCursor((c) => Math.max(c - 1, 0))} disabled={cursor <= 0}>
                  ← {t.prev}
                </button>
                <button type="button" className="secondary" onClick={() => setCursor((c) => Math.min(c + 1, visible.length - 1))} disabled={cursor >= visible.length - 1}>
                  {t.next} →
                </button>
              </div>
            </div>
          )}
        </>
      )}
    </>
  );
}
