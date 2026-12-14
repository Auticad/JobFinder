import { useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { interviewApi } from '../api/client.js';
import { groupForPrint, LEVELS, levelLabel, PRINT_MODES } from '../trainingUtils.js';

const MODE_LABEL = {
  it: {
    questions: 'Solo domande',
    answers: 'Domande con risposte',
    key: 'Domande, soluzioni in fondo',
  },
  en: {
    questions: 'Questions only',
    answers: 'Questions with answers',
    key: 'Questions, answers at the end',
  },
};

const TEXT = {
  it: {
    titleTech: 'Domande di colloquio tecniche', titleHr: 'Domande di colloquio HR', topics: 'Argomenti', levels: 'Livelli', mode: 'Contenuto', kind: 'Tipo',
    techBtn: 'Tecniche', hrBtn: 'Colloquio HR', all: 'Tutti', lines: 'Righe per scrivere la risposta', print: 'Stampa o salva in PDF', back: '← Torna all\'allenamento',
    hint: 'Nella finestra di stampa scegli «Salva come PDF» come stampante. Le risposte sono brevi, come a un colloquio.',
    count: (n) => `${n} domande`, answers: 'Soluzioni', empty: 'Nessuna domanda con questi filtri.', lang: 'Lingua', loading: 'Caricamento…',
    prepared: 'Preparato con JobFinder', level: 'Livello',
  },
  en: {
    titleTech: 'Technical interview questions', titleHr: 'HR interview questions', topics: 'Topics', levels: 'Levels', mode: 'Content', kind: 'Type',
    techBtn: 'Technical', hrBtn: 'HR interview', all: 'All', lines: 'Lines to write the answer', print: 'Print or save as PDF', back: '← Back to training',
    hint: 'In the print dialog choose "Save as PDF" as the printer. Answers are short, as in an interview.',
    count: (n) => `${n} questions`, answers: 'Answers', empty: 'No question matches these filters.', lang: 'Language', loading: 'Loading…',
    prepared: 'Prepared with JobFinder', level: 'Level',
  },
};

/**
 * Versione stampabile delle domande: si scelgono lingua, argomenti, livelli e contenuto, poi «Stampa» e, come stampante,
 * «Salva come PDF». I comandi non compaiono in stampa. In modalità «soluzioni in fondo» il numero della domanda rimanda alla soluzione.
 */
export default function PrintQuestionsPage() {
  const [params] = useSearchParams();
  const [lang, setLang] = useState(params.get('lang') === 'en' ? 'en' : 'it');
  const [kind, setKind] = useState('tech');
  const [topics, setTopics] = useState([]);
  const [questions, setQuestions] = useState(null);
  const [error, setError] = useState('');
  const [topicSet, setTopicSet] = useState(() => new Set());
  const [levelSet, setLevelSet] = useState(() => new Set());
  const [mode, setMode] = useState('key');
  const [lines, setLines] = useState(false);

  const t = TEXT[lang];

  useEffect(() => {
    let cancelled = false;
    setQuestions(null);
    Promise.all([interviewApi.topics(lang), interviewApi.questions(lang)])
      .then(([tp, qs]) => {
        if (cancelled) return;
        setTopics(tp);
        setQuestions(qs);
      })
      .catch((e) => !cancelled && setError(e.message));
    return () => {
      cancelled = true;
    };
  }, [lang]);

  const kindTopics = useMemo(() => topics.filter((x) => x.kind === kind), [topics, kind]);
  const kindQuestions = useMemo(() => (questions ?? []).filter((q) => q.kind === kind), [questions, kind]);
  const doc = useMemo(
    () => groupForPrint(kindQuestions, kindTopics, { topicSet: kind === 'hr' ? new Set() : topicSet, levelSet }),
    [kindQuestions, kindTopics, topicSet, levelSet, kind],
  );

  function toggle(set, setter, value) {
    const next = new Set(set);
    if (next.has(value)) next.delete(value);
    else next.add(value);
    setter(next);
  }

  const withAnswersInline = mode === 'answers';
  const withAnswerKey = mode === 'key';

  function item(i) {
    return (
      <li key={i.id} className="print-q" value={i.n}>
        <div className="print-q-head">
          <span className="print-level">{levelLabel(i.level, lang)}</span>
          <span className="print-id">{i.id}</span>
        </div>
        <p className="print-q-text">{i.question}</p>
        {withAnswersInline && <p className="print-a"><strong>→</strong> {i.answer}</p>}
        {lines && !withAnswersInline && (
          <div className="print-lines" aria-hidden>
            <span /><span /><span />
          </div>
        )}
      </li>
    );
  }

  const title = kind === 'hr' ? t.titleHr : t.titleTech;
  const today = new Date().toLocaleDateString(lang === 'en' ? 'en-GB' : 'it-IT', { day: 'numeric', month: 'long', year: 'numeric' });

  return (
    <div className="print-page">
      <div className="print-controls no-print">
        <div className="print-controls-top">
          <Link to="/training" className="link-button small">{t.back}</Link>
          <button type="button" className="primary" onClick={() => window.print()} disabled={doc.total === 0}>
            🖨 {t.print}
          </button>
        </div>
        <p className="small muted">{t.hint}</p>
        {error && <div className="alert" role="alert">{error}</div>}

        <div className="training-group">
          <span className="small muted">{t.lang}</span>
          <div className="training-chips">
            {['it', 'en'].map((l) => (
              <button key={l} type="button" className={lang === l ? 'primary small' : 'secondary small'} aria-pressed={lang === l} onClick={() => setLang(l)}>
                {l === 'it' ? 'Italiano' : 'English'}
              </button>
            ))}
          </div>
        </div>
        <div className="training-group">
          <span className="small muted">{t.kind}</span>
          <div className="training-chips">
            {[['tech', t.techBtn], ['hr', t.hrBtn]].map(([k, label]) => (
              <button key={k} type="button" className={kind === k ? 'primary small' : 'secondary small'} aria-pressed={kind === k} onClick={() => setKind(k)}>
                {label}
              </button>
            ))}
          </div>
        </div>
        {kind === 'tech' && (
          <div className="training-group">
            <span className="small muted">{t.topics}</span>
            <div className="training-chips">
              <button type="button" className={topicSet.size === 0 ? 'primary small' : 'secondary small'} aria-pressed={topicSet.size === 0} onClick={() => setTopicSet(new Set())}>
                {t.all}
              </button>
              {kindTopics.map((x) => (
                <button key={x.topic} type="button" className={topicSet.has(x.topic) ? 'primary small' : 'secondary small'} aria-pressed={topicSet.has(x.topic)} onClick={() => toggle(topicSet, setTopicSet, x.topic)}>
                  {x.title}
                </button>
              ))}
            </div>
          </div>
        )}
        <div className="training-group">
          <span className="small muted">{t.levels}</span>
          <div className="training-chips">
            <button type="button" className={levelSet.size === 0 ? 'primary small' : 'secondary small'} aria-pressed={levelSet.size === 0} onClick={() => setLevelSet(new Set())}>
              {t.all}
            </button>
            {LEVELS.map((l) => (
              <button key={l.value} type="button" className={levelSet.has(l.value) ? 'primary small' : 'secondary small'} aria-pressed={levelSet.has(l.value)} onClick={() => toggle(levelSet, setLevelSet, l.value)}>
                {l[lang]}
              </button>
            ))}
          </div>
        </div>
        <div className="training-group">
          <span className="small muted">{t.mode}</span>
          <div className="training-chips">
            {PRINT_MODES.map((m) => (
              <button key={m} type="button" className={mode === m ? 'primary small' : 'secondary small'} aria-pressed={mode === m} onClick={() => setMode(m)}>
                {MODE_LABEL[lang][m]}
              </button>
            ))}
          </div>
          {!withAnswersInline && (
            <label className="switch small">
              <input type="checkbox" checked={lines} onChange={(e) => setLines(e.target.checked)} /> {t.lines}
            </label>
          )}
        </div>
        <p className="small"><strong>{t.count(doc.total)}</strong></p>
      </div>

      {!questions && !error && <p className="muted no-print">{t.loading}</p>}
      {questions && doc.total === 0 && <p className="muted no-print">{t.empty}</p>}

      {doc.total > 0 && (
        <article className="print-doc">
          <header className="print-title">
            <h1>JobFinder · {title}</h1>
            <p className="small">
              {t.count(doc.total)} · {t.level}: {levelSet.size === 0 ? t.all.toLowerCase() : LEVELS.filter((l) => levelSet.has(l.value)).map((l) => l[lang]).join(', ')} · {today}
            </p>
          </header>

          {doc.sections.map((s) => (
            <section key={s.topic} className="print-section">
              <h2>{s.title}</h2>
              <ol>{s.items.map(item)}</ol>
            </section>
          ))}

          {withAnswerKey && (
            <section className="print-section print-key">
              <h2>{t.answers}</h2>
              {doc.sections.map((s) => (
                <div key={s.topic} className="print-key-group">
                  <h3>{s.title}</h3>
                  <ol>
                    {s.items.map((i) => (
                      <li key={i.id} value={i.n}>{i.answer}</li>
                    ))}
                  </ol>
                </div>
              ))}
            </section>
          )}
          <footer className="print-foot small">{t.prepared}</footer>
        </article>
      )}
    </div>
  );
}
