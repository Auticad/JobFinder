// Funzioni pure della pagina Allenamento: filtri, progresso e testi. Nessun accesso alla rete né al browser.

export const LEVELS = [
  { value: 1, it: 'Base', en: 'Basic' },
  { value: 2, it: 'Intermedio', en: 'Intermediate' },
  { value: 3, it: 'Avanzato', en: 'Advanced' },
];

export const STATUS_FILTERS = ['all', 'new', 'review', 'known'];

/** Testi dell'interfaccia nelle due lingue del banco. */
export const TEXT = {
  it: {
    show: 'Mostra la risposta', hide: 'Nascondi la risposta', known: 'Sapevo', review: 'Da ripassare', clear: 'Togli il segno',
    all: 'Tutte', new: 'Non viste', reviewF: 'Da ripassare', knownF: 'Sapevo', level: 'Livello', topic: 'Argomento', state: 'Stato',
    tech: 'Tecniche', hr: 'Colloquio HR', answer: 'Risposta', empty: 'Nessuna domanda con questi filtri.',
    prev: 'Precedente', next: 'Successiva', list: 'Elenco', cards: 'Una alla volta', shuffle: 'Ordine casuale',
  },
  en: {
    show: 'Show the answer', hide: 'Hide the answer', known: 'I knew it', review: 'To review', clear: 'Clear mark',
    all: 'All', new: 'Not seen', reviewF: 'To review', knownF: 'I knew it', level: 'Level', topic: 'Topic', state: 'Status',
    tech: 'Technical', hr: 'HR interview', answer: 'Answer', empty: 'No question matches these filters.',
    prev: 'Previous', next: 'Next', list: 'List', cards: 'One at a time', shuffle: 'Random order',
  },
};

export function levelLabel(level, lang) {
  const l = LEVELS.find((x) => x.value === level);
  return l ? l[lang === 'en' ? 'en' : 'it'] : String(level);
}

/** Mappa id domanda → stato (KNOWN | REVIEW) a partire dalla lista dell'API. */
export function progressMap(marks) {
  const map = new Map();
  for (const m of marks ?? []) if (m.status) map.set(m.questionId, m.status);
  return map;
}

/**
 * Filtra le domande. topics: insieme di argomenti scelti (vuoto = tutti); level: 0 = tutti;
 * status: all | new (senza segno) | review | known.
 */
export function filterQuestions(questions, { topics = new Set(), level = 0, status = 'all' } = {}, marks = new Map()) {
  return questions.filter((q) => {
    if (topics.size > 0 && !topics.has(q.topic)) return false;
    if (level && q.level !== level) return false;
    const mark = marks.get(q.id);
    if (status === 'new') return !mark;
    if (status === 'review') return mark === 'REVIEW';
    if (status === 'known') return mark === 'KNOWN';
    return true;
  });
}

/** Totali di un gruppo di domande: quante sapute, da ripassare e non viste. */
export function summarize(questions, marks) {
  let known = 0;
  let review = 0;
  for (const q of questions) {
    const m = marks.get(q.id);
    if (m === 'KNOWN') known++;
    else if (m === 'REVIEW') review++;
  }
  const total = questions.length;
  return { total, known, review, unseen: total - known - review, percent: total === 0 ? 0 : Math.round((known / total) * 100) };
}

/** Riepilogo per argomento, nell'ordine dato dagli argomenti. */
export function summarizeByTopic(topics, questions, marks) {
  return topics.map((t) => ({ ...t, ...summarize(questions.filter((q) => q.topic === t.topic), marks) }));
}

/** Mescolamento ripetibile (stesso seme, stesso ordine) così l'ordine non cambia a ogni segno messo. */
export function shuffled(items, seed) {
  const out = [...items];
  let s = (seed >>> 0) || 1;
  const rnd = () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return s / 4294967296;
  };
  for (let i = out.length - 1; i > 0; i--) {
    const j = Math.floor(rnd() * (i + 1));
    [out[i], out[j]] = [out[j], out[i]];
  }
  return out;
}

/** Argomenti da preselezionare per un annuncio: solo quelli che esistono nel banco, senza ripetizioni. */
export function preselectedTopics(suggestions, availableTopics) {
  const known = new Set(availableTopics.map((t) => t.topic));
  const out = [];
  for (const s of suggestions ?? []) if (known.has(s.topic) && !out.includes(s.topic)) out.push(s.topic);
  return out;
}

/** Collegamento per preparare il colloquio di un annuncio. */
export function trainingLink(adId) {
  return `/training?ad=${adId}`;
}

// ---------------------------------------------------------------- valutazione IA (Fase 13)

export const ANSWER_MIN_CHARS = 10;
export const ANSWER_MAX_CHARS = 3000;

/** Testi della valutazione nelle due lingue del banco. */
export const REVIEW_TEXT = {
  it: {
    open: 'Rispondi e fatti valutare dall\'IA', close: 'Chiudi la valutazione', placeholder: 'Scrivi la risposta come la diresti al colloquio…',
    send: 'Valuta la mia risposta', sending: 'Valutazione in corso…', score: 'Punteggio', covered: 'Cosa hai detto bene', missing: 'Cosa manca',
    mistakes: 'Errori da correggere', advice: 'Consiglio', again: 'Scrivi un\'altra risposta', cached: 'Giudizio già ottenuto in precedenza: non ha usato la quota.',
    privacy: 'Al servizio di IA vanno solo la domanda, la risposta di riferimento e il tuo testo (non il CV né il profilo). Non scrivere dati personali.',
    caution: 'È il giudizio di un\'IA: può sbagliare. Confrontalo con la risposta di riferimento.',
    tooShort: `Scrivi almeno ${ANSWER_MIN_CHARS} caratteri`, verdict: { STRONG: 'Solida', PARTIAL: 'Parziale', WEAK: 'Da rivedere' },
  },
  en: {
    open: 'Answer and get AI feedback', close: 'Close the feedback box', placeholder: 'Write the answer the way you would say it in the interview…',
    send: 'Rate my answer', sending: 'Rating…', score: 'Score', covered: 'What you said well', missing: 'What is missing',
    mistakes: 'Mistakes to fix', advice: 'Advice', again: 'Write another answer', cached: 'Feedback already obtained earlier: it did not use your quota.',
    privacy: 'Only the question, the reference answer and your text are sent to the AI service (not your CV or profile). Do not write personal data.',
    caution: 'This is an AI\'s opinion and it can be wrong. Compare it with the reference answer.',
    tooShort: `Write at least ${ANSWER_MIN_CHARS} characters`, verdict: { STRONG: 'Solid', PARTIAL: 'Partial', WEAK: 'Needs work' },
  },
};

/** Stato del testo scritto: vuoto, troppo breve, valido o troppo lungo (conta i caratteri senza spazi ai bordi). */
export function answerState(text) {
  const n = String(text ?? '').trim().length;
  if (n === 0) return { chars: 0, valid: false, reason: 'empty' };
  if (n < ANSWER_MIN_CHARS) return { chars: n, valid: false, reason: 'short' };
  if (n > ANSWER_MAX_CHARS) return { chars: n, valid: false, reason: 'long' };
  return { chars: n, valid: true, reason: null };
}

/** Giudizio sintetico a partire dal punteggio: stesse soglie del server (8 solida, 5 parziale). */
export function verdictOf(score) {
  if (score >= 8) return 'STRONG';
  if (score >= 5) return 'PARTIAL';
  return 'WEAK';
}

// ---------------------------------------------------------------- versione stampabile (Fase 13)

export const PRINT_MODES = ['questions', 'answers', 'key'];

/**
 * Prepara il documento da stampare: domande filtrate per argomento e livello, raggruppate per argomento nell'ordine
 * del banco e numerate di seguito (il numero serve a trovare la soluzione in fondo).
 * topics: insieme di argomenti scelti (vuoto = tutti); levels: insieme di livelli (vuoto = tutti).
 */
export function groupForPrint(questions, topics, { topicSet = new Set(), levelSet = new Set() } = {}) {
  let n = 0;
  const sections = [];
  for (const topic of topics) {
    if (topicSet.size > 0 && !topicSet.has(topic.topic)) continue;
    const items = [];
    for (const q of questions) {
      if (q.topic !== topic.topic) continue;
      if (levelSet.size > 0 && !levelSet.has(q.level)) continue;
      items.push({ n: ++n, id: q.id, level: q.level, question: q.question, answer: q.answer });
    }
    if (items.length > 0) sections.push({ topic: topic.topic, title: topic.title, items });
  }
  return { sections, total: n };
}
