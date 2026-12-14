import { describe, expect, it } from 'vitest';
import {
  answeredCount, barPercent, buildAnswers, canEvaluate, charState, clearSession, decimal, formatClock, loadSession, MAX_CHARS,
  newSession, remainingSeconds, saveSession, SIM_STORAGE_NAME, trend, validSession, weakQuestionIds,
} from '../simulationUtils.js';

function fakeStorage(initial = {}) {
  const data = { ...initial };
  return { getItem: (k) => (k in data ? data[k] : null), setItem: (k, v) => { data[k] = v; }, removeItem: (k) => { delete data[k]; }, data };
}

const QUESTIONS = [
  { id: 'hr-01', topic: 'hr', kind: 'hr', level: 1, text: 'Parlami di te' },
  { id: 'java-01', topic: 'java', kind: 'tech', level: 1, text: 'Cos\'è la JVM?' },
  { id: 'rest-01', topic: 'rest', kind: 'tech', level: 2, text: 'Cos\'è REST?' },
];

describe('timer', () => {
  it('formatta minuti e secondi e non va sotto zero', () => {
    expect(formatClock(0)).toBe('0:00');
    expect(formatClock(65)).toBe('1:05');
    expect(formatClock(300)).toBe('5:00');
    expect(formatClock(-12)).toBe('0:00');
    expect(formatClock('x')).toBe('0:00');
  });
  it('calcola i secondi rimasti e può scendere sotto zero', () => {
    expect(remainingSeconds(1000, 120, 1000)).toBe(120);
    expect(remainingSeconds(1000, 120, 31000)).toBe(90);
    expect(remainingSeconds(1000, 120, 131000 + 5000)).toBeLessThan(0);
    expect(remainingSeconds(1000, 0, 5000)).toBeNull();
    expect(remainingSeconds(null, 120, 5000)).toBeNull();
  });
});

describe('risposte', () => {
  it('conta solo le risposte abbastanza lunghe', () => {
    expect(answeredCount(['', '   ', 'breve', 'una risposta abbastanza lunga'])).toBe(1);
    expect(charState('abc')).toMatchObject({ chars: 3, tooShort: true, valid: false });
    expect(charState('x'.repeat(MAX_CHARS + 1)).tooLong).toBe(true);
    expect(charState('')).toMatchObject({ tooShort: false, valid: false });
  });
  it('prepara il corpo della richiesta nell\'ordine delle domande', () => {
    expect(buildAnswers(QUESTIONS, ['a', undefined, 'c'])).toEqual([
      { questionId: 'hr-01', answer: 'a' }, { questionId: 'java-01', answer: '' }, { questionId: 'rest-01', answer: 'c' },
    ]);
  });
  it('permette la valutazione solo con almeno una risposta valutabile e nessuna troppo lunga', () => {
    expect(canEvaluate(['', '', ''])).toBe(false);
    expect(canEvaluate(['una risposta valida', '', ''])).toBe(true);
    expect(canEvaluate(['una risposta valida', 'x'.repeat(MAX_CHARS + 1), ''])).toBe(false);
  });
});

describe('risultato', () => {
  const result = {
    items: [
      { questionId: 'a', skipped: true, evaluated: false, score: 0 },
      { questionId: 'b', skipped: false, evaluated: true, score: 4 },
      { questionId: 'c', skipped: false, evaluated: true, score: 5 },
      { questionId: 'd', skipped: false, evaluated: false, score: null },
      { questionId: 'e', skipped: false, evaluated: true, score: 9 },
    ],
  };
  it('indica da ripassare le saltate e quelle sotto 5, non le non valutate', () => {
    expect(weakQuestionIds(result)).toEqual(['a', 'b']);
    expect(weakQuestionIds(result, 6)).toEqual(['a', 'b', 'c']);
    expect(weakQuestionIds(null)).toEqual([]);
  });
  it('calcola la variazione rispetto alla simulazione precedente', () => {
    expect(trend([{ average: 6.7 }, { average: 5.2 }])).toEqual({ last: 6.7, previous: 5.2, delta: 1.5 });
    expect(trend([{ average: 4 }, { average: 5 }]).delta).toBe(-1);
    expect(trend([{ average: 4 }])).toBeNull();
    expect(trend(undefined)).toBeNull();
  });
  it('scrive i numeri e le barre', () => {
    expect(decimal(6.7)).toBe('6,7');
    expect(decimal(6.7, 'en')).toBe('6.7');
    expect(decimal(8)).toBe('8,0');
    expect(barPercent(7.5)).toBe(75);
    expect(barPercent(12)).toBe(100);
    expect(barPercent(-3)).toBe(0);
  });
});

describe('sessione nel browser', () => {
  it('salva, rilegge e cancella', () => {
    const st = fakeStorage();
    const s = newSession({ lang: 'it', kind: 'mixed', questions: [...QUESTIONS], timerSec: 180, now: 5000 });
    expect(s.texts).toEqual(['', '', '']);
    saveSession(s, st);
    expect(loadSession(st)).toEqual(s);
    clearSession(st);
    expect(loadSession(st)).toBeNull();
  });
  it('scarta valori guasti o incompleti senza rompersi', () => {
    expect(loadSession(fakeStorage({ [SIM_STORAGE_NAME]: 'non json' }))).toBeNull();
    expect(loadSession(fakeStorage({ [SIM_STORAGE_NAME]: '{"lang":"it"}' }))).toBeNull();
    const ok = newSession({ lang: 'en', kind: 'tech', questions: [...QUESTIONS], timerSec: 0, now: 1 });
    expect(validSession({ ...ok, index: 3 })).toBe(false);
    expect(validSession({ ...ok, texts: ['a'] })).toBe(false);
    expect(validSession({ ...ok, timerSec: 77 })).toBe(false);
    expect(validSession({ ...ok, questions: QUESTIONS.slice(0, 2), texts: ['', ''] })).toBe(false);
    expect(validSession({ ...ok, lang: 'fr' })).toBe(false);
    expect(validSession(ok)).toBe(true);
  });
  it('non si rompe se l\'archivio manca o lancia errori', () => {
    const broken = { getItem: () => { throw new Error('bloccato'); }, setItem: () => { throw new Error('pieno'); }, removeItem: () => { throw new Error('x'); } };
    expect(loadSession(broken)).toBeNull();
    expect(() => saveSession({}, broken)).not.toThrow();
    expect(() => clearSession(broken)).not.toThrow();
    expect(loadSession(null)).toBeNull();
    expect(() => saveSession({}, null)).not.toThrow();
  });
});
