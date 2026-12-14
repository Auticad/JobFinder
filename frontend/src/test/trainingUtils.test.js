import { describe, expect, it } from 'vitest';
import {
  filterQuestions,
  levelLabel,
  preselectedTopics,
  progressMap,
  shuffled,
  summarize,
  summarizeByTopic,
  trainingLink,
} from '../trainingUtils.js';

const QUESTIONS = [
  { id: 'java-01', topic: 'java', level: 1 },
  { id: 'java-02', topic: 'java', level: 2 },
  { id: 'react-01', topic: 'react', level: 1 },
  { id: 'react-02', topic: 'react', level: 3 },
];

describe('progressMap', () => {
  it('ignora i segni vuoti e gestisce l\'assenza di dati', () => {
    const m = progressMap([{ questionId: 'java-01', status: 'KNOWN' }, { questionId: 'java-02', status: null }]);
    expect(m.get('java-01')).toBe('KNOWN');
    expect(m.has('java-02')).toBe(false);
    expect(progressMap(undefined).size).toBe(0);
  });
});

describe('filterQuestions', () => {
  const marks = progressMap([{ questionId: 'java-01', status: 'KNOWN' }, { questionId: 'react-01', status: 'REVIEW' }]);

  it('senza filtri restituisce tutto', () => {
    expect(filterQuestions(QUESTIONS, {}, marks)).toHaveLength(4);
  });
  it('filtra per argomento e per livello', () => {
    expect(filterQuestions(QUESTIONS, { topics: new Set(['react']) }, marks).map((q) => q.id)).toEqual(['react-01', 'react-02']);
    expect(filterQuestions(QUESTIONS, { level: 1 }, marks).map((q) => q.id)).toEqual(['java-01', 'react-01']);
  });
  it('filtra per stato', () => {
    expect(filterQuestions(QUESTIONS, { status: 'known' }, marks).map((q) => q.id)).toEqual(['java-01']);
    expect(filterQuestions(QUESTIONS, { status: 'review' }, marks).map((q) => q.id)).toEqual(['react-01']);
    expect(filterQuestions(QUESTIONS, { status: 'new' }, marks).map((q) => q.id)).toEqual(['java-02', 'react-02']);
  });
  it('combina i filtri', () => {
    expect(filterQuestions(QUESTIONS, { topics: new Set(['java']), level: 2, status: 'new' }, marks).map((q) => q.id)).toEqual(['java-02']);
  });
});

describe('summarize', () => {
  const marks = progressMap([{ questionId: 'java-01', status: 'KNOWN' }, { questionId: 'java-02', status: 'REVIEW' }]);

  it('conta sapute, da ripassare e non viste', () => {
    expect(summarize(QUESTIONS, marks)).toEqual({ total: 4, known: 1, review: 1, unseen: 2, percent: 25 });
  });
  it('con zero domande la percentuale è 0 e non si divide per zero', () => {
    expect(summarize([], marks)).toEqual({ total: 0, known: 0, review: 0, unseen: 0, percent: 0 });
  });
  it('raggruppa per argomento nell\'ordine ricevuto', () => {
    const rows = summarizeByTopic([{ topic: 'react', title: 'React' }, { topic: 'java', title: 'Java' }], QUESTIONS, marks);
    expect(rows.map((r) => r.topic)).toEqual(['react', 'java']);
    expect(rows[1]).toMatchObject({ total: 2, known: 1, review: 1, percent: 50 });
  });
});

describe('shuffled', () => {
  it('con lo stesso seme dà lo stesso ordine, senza perdere elementi né toccare l\'originale', () => {
    const src = [1, 2, 3, 4, 5, 6, 7, 8];
    const a = shuffled(src, 42);
    expect(shuffled(src, 42)).toEqual(a);
    expect([...a].sort()).toEqual(src);
    expect(src).toEqual([1, 2, 3, 4, 5, 6, 7, 8]);
  });
  it('semi diversi danno ordini diversi', () => {
    const src = Array.from({ length: 20 }, (_, i) => i);
    expect(shuffled(src, 1)).not.toEqual(shuffled(src, 2));
  });
});

describe('preselectedTopics, levelLabel, trainingLink', () => {
  it('tiene solo argomenti esistenti, senza doppioni', () => {
    const avail = [{ topic: 'java' }, { topic: 'react' }];
    expect(preselectedTopics([{ topic: 'java' }, { topic: 'cobol' }, { topic: 'java' }, { topic: 'react' }], avail)).toEqual(['java', 'react']);
    expect(preselectedTopics(undefined, avail)).toEqual([]);
  });
  it('i livelli hanno nome nelle due lingue', () => {
    expect(levelLabel(1, 'it')).toBe('Base');
    expect(levelLabel(3, 'en')).toBe('Advanced');
    expect(levelLabel(9, 'it')).toBe('9');
  });
  it('il collegamento porta all\'annuncio scelto', () => {
    expect(trainingLink(7)).toBe('/training?ad=7');
  });
});
