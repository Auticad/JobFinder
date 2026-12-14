import { describe, expect, it } from 'vitest';
import { ANSWER_MAX_CHARS, ANSWER_MIN_CHARS, answerState, groupForPrint, REVIEW_TEXT, verdictOf } from '../trainingUtils.js';

const topics = [
  { topic: 'java', title: 'Java' },
  { topic: 'docker', title: 'Docker' },
  { topic: 'react', title: 'React' },
];
const questions = [
  { id: 'java-01', topic: 'java', level: 1, question: 'Q1', answer: 'A1' },
  { id: 'java-02', topic: 'java', level: 3, question: 'Q2', answer: 'A2' },
  { id: 'docker-01', topic: 'docker', level: 2, question: 'Q3', answer: 'A3' },
];

describe('answerState', () => {
  it('distingue vuoto, breve, valido e lungo', () => {
    expect(answerState('').reason).toBe('empty');
    expect(answerState('   ').reason).toBe('empty');
    expect(answerState(undefined).reason).toBe('empty');
    expect(answerState('abc').reason).toBe('short');
    expect(answerState('a'.repeat(ANSWER_MIN_CHARS)).valid).toBe(true);
    expect(answerState('a'.repeat(ANSWER_MAX_CHARS)).valid).toBe(true);
    expect(answerState('a'.repeat(ANSWER_MAX_CHARS + 1)).reason).toBe('long');
  });
  it('conta i caratteri senza gli spazi ai bordi', () => {
    expect(answerState('  ciao  ').chars).toBe(4);
  });
});

describe('verdictOf', () => {
  it('usa le stesse soglie del server', () => {
    expect(verdictOf(10)).toBe('STRONG');
    expect(verdictOf(8)).toBe('STRONG');
    expect(verdictOf(7)).toBe('PARTIAL');
    expect(verdictOf(5)).toBe('PARTIAL');
    expect(verdictOf(4)).toBe('WEAK');
    expect(verdictOf(0)).toBe('WEAK');
  });
  it('ogni giudizio ha un testo in italiano e in inglese', () => {
    for (const lang of ['it', 'en']) for (const v of ['STRONG', 'PARTIAL', 'WEAK']) expect(REVIEW_TEXT[lang].verdict[v]).toBeTruthy();
  });
});

describe('groupForPrint', () => {
  it('raggruppa nell\'ordine degli argomenti e numera di seguito', () => {
    const doc = groupForPrint(questions, topics);
    expect(doc.total).toBe(3);
    expect(doc.sections.map((s) => s.topic)).toEqual(['java', 'docker']);   // react non ha domande: niente sezione vuota
    expect(doc.sections.flatMap((s) => s.items.map((i) => i.n))).toEqual([1, 2, 3]);
  });
  it('filtra per argomento e per livello e rinumera', () => {
    const doc = groupForPrint(questions, topics, { topicSet: new Set(['java']), levelSet: new Set([3]) });
    expect(doc.total).toBe(1);
    expect(doc.sections[0].items[0]).toMatchObject({ n: 1, id: 'java-02' });
  });
  it('un filtro che non trova nulla dà un documento vuoto', () => {
    const doc = groupForPrint(questions, topics, { levelSet: new Set([9]) });
    expect(doc).toEqual({ sections: [], total: 0 });
  });
});
