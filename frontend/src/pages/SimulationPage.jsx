import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { interviewApi } from '../api/client.js';
import AiNotice, { useAiStatus } from '../components/AiNotice.jsx';
import SimulationResult from '../components/SimulationResult.jsx';
import SimulationRun from '../components/SimulationRun.jsx';
import { aiBlockedReason, aiReady } from '../aiUtils.js';
import { LEVELS } from '../trainingUtils.js';
import {
  buildAnswers, clearSession, COUNTS, decimal, formatClock, KINDS, loadSession, newSession, saveSession, TIMERS, trend, verdictClass,
} from '../simulationUtils.js';

const LANG_KEY = 'jf.training.lang';   // la stessa lingua dell'Allenamento

function storedLanguage() {
  try {
    return window.localStorage.getItem(LANG_KEY) === 'en' ? 'en' : 'it';
  } catch {
    return 'it';
  }
}

const KIND_LABEL = { mixed: 'Mista (HR e tecniche)', tech: 'Solo tecniche', hr: 'Solo HR' };
const KIND_SHORT = { mixed: 'Mista', tech: 'Tecniche', hr: 'HR' };

function when(value) {
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? '' : d.toLocaleString('it-IT', { dateStyle: 'short', timeStyle: 'short' });
}

/**
 * Simulazione di colloquio: poche domande una alla volta, senza suggerimenti, poi una sola valutazione con IA per tutte.
 * Le risposte restano nel browser fino alla valutazione e non vengono salvate dal portale; si conservano solo i punteggi.
 */
export default function SimulationPage() {
  const [session, setSession] = useState(() => loadSession());
  const [phase, setPhase] = useState(() => (loadSession() ? 'run' : 'setup'));
  const [result, setResult] = useState(null);
  const [resultQuestions, setResultQuestions] = useState([]);
  const [resultLang, setResultLang] = useState('it');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const [lang, setLang] = useState(storedLanguage);
  const [kind, setKind] = useState('mixed');
  const [topics, setTopics] = useState([]);
  const [chosen, setChosen] = useState(() => new Set());
  const [level, setLevel] = useState(0);
  const [count, setCount] = useState(6);
  const [timerSec, setTimerSec] = useState(0);
  const [skipKnown, setSkipKnown] = useState(false);

  const [history, setHistory] = useState(null);
  const [opened, setOpened] = useState(null);   // { id, detail }
  const [confirmDelete, setConfirmDelete] = useState(null);

  const { status: aiStatus, error: aiError, refresh: refreshAi, setStatus: setAiStatus } = useAiStatus();
  const ready = aiReady(aiStatus);

  const loadHistory = useCallback(async () => {
    try {
      setHistory(await interviewApi.simulations());
    } catch (e) {
      setError(e.message);
    }
  }, []);

  useEffect(() => {
    loadHistory();
  }, [loadHistory]);

  useEffect(() => {
    let cancelled = false;
    interviewApi.topics(lang).then((list) => {
      if (!cancelled) setTopics(list);
    }).catch((e) => {
      if (!cancelled) setError(e.message);
    });
    return () => { cancelled = true; };
  }, [lang]);

  const techTopics = useMemo(() => topics.filter((x) => x.kind === 'tech'), [topics]);
  const topicTitle = useMemo(() => new Map(topics.map((x) => [x.topic, x.title])), [topics]);

  function toggleTopic(topic) {
    setChosen((prev) => {
      const next = new Set(prev);
      if (next.has(topic)) next.delete(topic);
      else next.add(topic);
      return next;
    });
  }

  function update(next) {
    setSession(next);
    saveSession(next);
  }

  async function start() {
    setBusy(true);
    setError('');
    try {
      const body = { lang, kind, level: level || null, count, skipKnown, topics: kind === 'hr' ? [] : [...chosen] };
      const started = await interviewApi.simulationStart(body);
      const s = newSession({ lang: started.lang, kind: started.kind, questions: started.questions, timerSec });
      update(s);
      setResult(null);
      setPhase('run');
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  }

  async function finish(finalSession) {
    setSession(finalSession);
    saveSession(finalSession);
    setPhase('evaluating');
    setBusy(true);
    setError('');
    try {
      const res = await interviewApi.simulationEvaluate(finalSession.lang, buildAnswers(finalSession.questions, finalSession.texts));
      setResult(res);
      setResultQuestions(finalSession.questions);
      setResultLang(finalSession.lang);
      clearSession();
      setSession(null);
      setPhase('result');
      loadHistory();
    } catch (e) {
      setError(e.message);
      setPhase('run');   // le risposte restano nel browser: si può riprovare
    } finally {
      setBusy(false);
      refreshAi();
    }
  }

  function stop() {
    if (!window.confirm('Interrompere la simulazione? Le risposte scritte andranno perse.')) return;
    clearSession();
    setSession(null);
    setPhase('setup');
    setError('');
  }

  function restart() {
    setResult(null);
    setPhase('setup');
    setError('');
  }

  async function openDetail(id) {
    if (opened?.id === id) {
      setOpened(null);
      return;
    }
    try {
      setOpened({ id, detail: await interviewApi.simulation(id) });
    } catch (e) {
      setError(e.message);
    }
  }

  async function remove(id) {
    try {
      await interviewApi.deleteSimulation(id);
      setConfirmDelete(null);
      if (opened?.id === id) setOpened(null);
      loadHistory();
    } catch (e) {
      setError(e.message);
    }
  }

  const change = history ? trend(history) : null;

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Simulazione di colloquio</h1>
          <p className="muted">
            Poche domande una alla volta, senza suggerimenti e senza tornare indietro, come a un colloquio. Alla fine l'IA valuta tutte le risposte
            in una sola richiesta. Le risposte restano nel browser fino a quel momento e il portale non le salva: conserva solo i punteggi.
          </p>
        </div>
        <Link className="button secondary small sim-back" to="/training">← Allenamento</Link>
      </header>

      {error && <div className="alert" role="alert">{error}</div>}

      {phase === 'run' && session && (
        <SimulationRun session={session} topicTitle={topicTitle} busy={busy} onChange={update} onFinish={finish} onStop={stop} />
      )}

      {phase === 'evaluating' && (
        <section className="card" role="status" aria-live="polite">
          <p><strong>Valutazione in corso…</strong></p>
          <p className="small muted">Di solito basta qualche decina di secondi. Non chiudere la pagina: le tue risposte sono ancora nel browser.</p>
        </section>
      )}

      {phase === 'result' && result && (
        <SimulationResult result={result} questions={resultQuestions} lang={resultLang} topicTitle={topicTitle} onNew={restart} />
      )}

      {phase === 'setup' && (
        <>
          <details className="training-ai" open={!ready}>
            <summary>
              Valutazione con IA: {!aiStatus ? 'verifica in corso' : ready ? 'attiva' : aiBlockedReason(aiStatus)}
            </summary>
            <p className="small muted">
              La simulazione usa una sola richiesta di IA alla fine, qualunque sia il numero di domande. Alla valutazione partono verso il servizio
              di IA solo le domande, le risposte di riferimento e quello che hai scritto: niente CV né profilo. Senza IA attiva e consenso non si può iniziare,
              così non scrivi risposte che poi non puoi far valutare.
            </p>
            <AiNotice status={aiStatus} error={aiError} onChange={setAiStatus} />
          </details>

          <section className="card training-filters" aria-label="Impostazioni">
            <div className="training-group">
              <span className="small muted">Lingua delle domande e delle risposte</span>
              <div className="training-chips">
                {['it', 'en'].map((l) => (
                  <button key={l} type="button" className={lang === l ? 'primary small' : 'secondary small'} aria-pressed={lang === l} onClick={() => setLang(l)}>
                    {l === 'it' ? 'Italiano' : 'English'}
                  </button>
                ))}
              </div>
            </div>
            <div className="training-group">
              <span className="small muted">Tipo di colloquio</span>
              <div className="training-chips">
                {KINDS.map((k) => (
                  <button key={k} type="button" className={kind === k ? 'primary small' : 'secondary small'} aria-pressed={kind === k} onClick={() => setKind(k)}>
                    {KIND_LABEL[k]}
                  </button>
                ))}
              </div>
            </div>
            {kind !== 'hr' && (
              <div className="training-group">
                <span className="small muted">Argomenti tecnici (nessuno scelto = tutti)</span>
                <div className="training-chips">
                  {techTopics.map((x) => (
                    <button key={x.topic} type="button" className={chosen.has(x.topic) ? 'primary small' : 'secondary small'} aria-pressed={chosen.has(x.topic)} onClick={() => toggleTopic(x.topic)}>
                      {x.title}
                    </button>
                  ))}
                </div>
              </div>
            )}
            <div className="training-group">
              <span className="small muted">Livello</span>
              <div className="training-chips">
                {[{ value: 0, it: 'Tutti' }, ...LEVELS].map((l) => (
                  <button key={l.value} type="button" className={level === l.value ? 'primary small' : 'secondary small'} aria-pressed={level === l.value} onClick={() => setLevel(l.value)}>
                    {l.it}
                  </button>
                ))}
              </div>
            </div>
            <div className="training-group">
              <span className="small muted">Numero di domande</span>
              <div className="training-chips">
                {COUNTS.map((n) => (
                  <button key={n} type="button" className={count === n ? 'primary small' : 'secondary small'} aria-pressed={count === n} onClick={() => setCount(n)}>
                    {n}
                  </button>
                ))}
              </div>
            </div>
            <div className="training-group">
              <span className="small muted">Tempo per domanda (solo indicativo: non blocca nulla)</span>
              <div className="training-chips">
                {TIMERS.map((s) => (
                  <button key={s} type="button" className={timerSec === s ? 'primary small' : 'secondary small'} aria-pressed={timerSec === s} onClick={() => setTimerSec(s)}>
                    {s === 0 ? 'Senza timer' : `${formatClock(s)} min`}
                  </button>
                ))}
              </div>
            </div>
            <div className="training-group training-options">
              <label className="small">
                <input type="checkbox" checked={skipKnown} onChange={(e) => setSkipKnown(e.target.checked)} /> Evita le domande che hai segnato «Sapevo»
              </label>
            </div>
            <div className="training-actions">
              <button type="button" className="primary" disabled={busy || !ready} title={ready ? undefined : aiBlockedReason(aiStatus) ?? undefined} onClick={start}>
                {busy ? 'Preparazione…' : 'Inizia la simulazione'}
              </button>
              {!ready && aiStatus && <span className="small muted">{aiBlockedReason(aiStatus)}</span>}
            </div>
          </section>

          <section className="card" aria-label="Storico">
            <h2>Le tue simulazioni</h2>
            {history === null && <p className="muted small">Caricamento…</p>}
            {history && history.length === 0 && <p className="muted small">Nessuna simulazione ancora: dopo la prima vedrai qui l'andamento.</p>}
            {change && (
              <p className="small">
                Ultima media <strong>{decimal(change.last)}</strong>, precedente {decimal(change.previous)}:{' '}
                {change.delta === 0 ? 'invariata' : `${change.delta > 0 ? '+' : ''}${decimal(change.delta)}`}.
                <span className="muted"> Con poche prove e domande diverse ogni volta è un'indicazione, non una misura.</span>
              </p>
            )}
            {history && history.length > 0 && (
              <ul className="sim-history">
                {history.map((h) => (
                  <li key={h.id}>
                    <div className="sim-history-row">
                      <span className="small">{when(h.createdAt)}</span>
                      <span className="chip">{KIND_SHORT[h.kind]}</span>
                      <span className="small muted">{h.total} domande{h.lang === 'en' ? ' · EN' : ''}</span>
                      <strong>{decimal(h.average)}/10</strong>
                      <span className="small muted">{h.skipped > 0 ? `${h.skipped} saltate` : ''}</span>
                      <span className="training-spacer" />
                      <button type="button" className="link-button small" aria-expanded={opened?.id === h.id} onClick={() => openDetail(h.id)}>
                        {opened?.id === h.id ? 'Chiudi' : 'Dettaglio'}
                      </button>
                      {confirmDelete === h.id ? (
                        <span className="small">
                          <button type="button" className="danger small" onClick={() => remove(h.id)}>Elimina</button>{' '}
                          <button type="button" className="secondary small" onClick={() => setConfirmDelete(null)}>No</button>
                        </span>
                      ) : (
                        <button type="button" className="link-button small" onClick={() => setConfirmDelete(h.id)}>Elimina</button>
                      )}
                    </div>
                    {opened?.id === h.id && (
                      <ol className="sim-history-detail small">
                        {opened.detail.items.map((it) => (
                          <li key={it.position}>
                            <span className="chip">{it.questionId}</span>{' '}
                            {it.topic ? (it.kind === 'hr' ? 'HR' : topicTitle.get(it.topic) ?? it.topic) : 'domanda non più nel banco'}:{' '}
                            {it.skipped ? 'saltata' : it.score === null ? 'non valutata' : <strong className={verdictClass(it.score >= 8 ? 'STRONG' : it.score >= 5 ? 'PARTIAL' : 'WEAK')}>{it.score}/10</strong>}
                          </li>
                        ))}
                        <li className="muted">Non conservo il testo delle risposte né i commenti dell'IA, solo i punteggi.</li>
                      </ol>
                    )}
                  </li>
                ))}
              </ul>
            )}
          </section>
        </>
      )}
    </>
  );
}

