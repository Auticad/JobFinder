// Funzioni pure della simulazione di colloquio: sessione nel browser, timer, punteggi e testi. Nessun accesso alla rete.
// Il testo delle risposte resta solo nel browser (sessionStorage, finché la scheda è aperta) e parte verso il portale
// soltanto quando si chiede la valutazione.

export const SIM_STORAGE_NAME = 'jf.simulation.v1';
export const COUNTS = [5, 6, 8, 10];
export const KINDS = ['mixed', 'tech', 'hr'];
export const TIMERS = [0, 120, 180, 300];   // secondi per domanda; 0 = senza timer
export const MIN_CHARS = 10;
export const MAX_CHARS = 3000;
export const WEAK_BELOW = 5;

export const SIM_TEXT = {
  it: {
    question: 'Domanda', of: 'di', placeholder: 'Scrivi la risposta come la diresti a voce, in poche frasi…',
    next: 'Avanti', skip: 'Salta', finish: 'Termina e valuta', stop: 'Interrompi', timeUp: 'Tempo scaduto: puoi comunque completare la risposta.',
    short: 'troppo corta per essere valutata', result: 'Risultato', average: 'Media', answered: 'Valutate', skipped: 'Saltate',
    strengths: 'Punti di forza', weaknesses: 'Da migliorare', advice: 'Cosa fare adesso', tip: 'Consiglio', topics: 'Media per argomento (dal più debole)',
    details: 'Dettaglio delle risposte', covered: 'Detto bene', missing: 'Mancava', mistakes: 'Errori', notEvaluated: 'Non valutata dall\'IA',
    skippedItem: 'Saltata (vale 0)', verdict: { STRONG: 'Solida', PARTIAL: 'Parziale', WEAK: 'Da rivedere' }, hr: 'Colloquio HR',
  },
  en: {
    question: 'Question', of: 'of', placeholder: 'Write your answer as you would say it aloud, in a few sentences…',
    next: 'Next', skip: 'Skip', finish: 'Finish and review', stop: 'Stop', timeUp: 'Time is up: you can still finish your answer.',
    short: 'too short to be reviewed', result: 'Result', average: 'Average', answered: 'Reviewed', skipped: 'Skipped',
    strengths: 'Strengths', weaknesses: 'To improve', advice: 'What to do next', tip: 'Tip', topics: 'Average by topic (weakest first)',
    details: 'Answer details', covered: 'Covered', missing: 'Missing', mistakes: 'Mistakes', notEvaluated: 'Not reviewed by the AI',
    skippedItem: 'Skipped (counts as 0)', verdict: { STRONG: 'Solid', PARTIAL: 'Partial', WEAK: 'Needs work' }, hr: 'HR interview',
  },
};

/** mm:ss a partire da un numero di secondi (mai negativo). */
export function formatClock(seconds) {
  const s = Math.max(0, Math.floor(Number(seconds) || 0));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}

/** Secondi rimasti; null se il timer è spento. Può scendere sotto zero: la domanda non si blocca. */
export function remainingSeconds(startedAt, limitSec, now) {
  if (!limitSec || !startedAt) return null;
  return Math.ceil(limitSec - (now - startedAt) / 1000);
}

export function charState(text) {
  const chars = String(text ?? '').trim().length;
  return { chars, tooShort: chars > 0 && chars < MIN_CHARS, tooLong: chars > MAX_CHARS, valid: chars >= MIN_CHARS && chars <= MAX_CHARS };
}

/** Quante risposte sono abbastanza lunghe da essere valutate. */
export function answeredCount(texts) {
  return texts.filter((t) => String(t ?? '').trim().length >= MIN_CHARS).length;
}

/** Corpo della richiesta di valutazione: le domande nell'ordine in cui sono state fatte. */
export function buildAnswers(questions, texts) {
  return questions.map((q, i) => ({ questionId: q.id, answer: String(texts[i] ?? '') }));
}

/** Si può chiedere la valutazione solo se almeno una risposta è valutabile e nessuna supera il limite. */
export function canEvaluate(texts) {
  return answeredCount(texts) > 0 && texts.every((t) => String(t ?? '').trim().length <= MAX_CHARS);
}

/** Domande da ripassare dopo una simulazione: saltate o con punteggio basso. Quelle non valutate dall'IA non contano. */
export function weakQuestionIds(result, below = WEAK_BELOW) {
  return (result?.items ?? [])
    .filter((it) => it.skipped || (it.evaluated && it.score < below))
    .map((it) => it.questionId);
}

/** Variazione tra l'ultima simulazione e la precedente (lo storico arriva dalla più recente). */
export function trend(entries) {
  if (!entries || entries.length < 2) return null;
  const last = entries[0].average;
  const previous = entries[1].average;
  return { last, previous, delta: Math.round((last - previous) * 10) / 10 };
}

export function barPercent(average) {
  return Math.max(0, Math.min(100, Math.round(Number(average) * 10)));
}

export function verdictClass(verdict) {
  return `training-verdict-${String(verdict || 'weak').toLowerCase()}`;
}

/** Il numero con la virgola, come si scrive in italiano: 6,7. */
export function decimal(n, lang = 'it') {
  const s = Number(n).toFixed(1);
  return lang === 'en' ? s : s.replace('.', ',');
}

// ---------------------------------------------------------------- sessione nel browser

function defaultStorage() {
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

export function newSession({ lang, kind, questions, timerSec, now = Date.now() }) {
  return { lang, kind, questions, texts: questions.map(() => ''), index: 0, timerSec, startedAt: now };
}

/** Controlla che quello che c'è nel browser abbia la forma giusta: un valore guasto non deve rompere la pagina. */
export function validSession(s) {
  return !!s && typeof s === 'object'
    && (s.lang === 'it' || s.lang === 'en')
    && Array.isArray(s.questions) && s.questions.length >= 3 && s.questions.length <= 10
    && s.questions.every((q) => q && typeof q.id === 'string' && typeof q.text === 'string')
    && Array.isArray(s.texts) && s.texts.length === s.questions.length && s.texts.every((t) => typeof t === 'string')
    && Number.isInteger(s.index) && s.index >= 0 && s.index < s.questions.length
    && TIMERS.includes(s.timerSec) && typeof s.startedAt === 'number';
}

export function loadSession(storage = defaultStorage()) {
  try {
    const raw = storage?.getItem(SIM_STORAGE_NAME);
    if (!raw) return null;
    const s = JSON.parse(raw);
    return validSession(s) ? s : null;
  } catch {
    return null;
  }
}

export function saveSession(session, storage = defaultStorage()) {
  try {
    storage?.setItem(SIM_STORAGE_NAME, JSON.stringify(session));
  } catch {
    // archivio pieno o bloccato: la sessione vale solo finché la pagina resta aperta
  }
}

export function clearSession(storage = defaultStorage()) {
  try {
    storage?.removeItem(SIM_STORAGE_NAME);
  } catch {
    // niente da fare
  }
}
