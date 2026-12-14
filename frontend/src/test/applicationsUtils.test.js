import { describe, expect, it } from 'vitest';
import {
  applyUpdate,
  BOARD_COLUMNS,
  columnOf,
  COLUMN_LABEL,
  daysInColumn,
  daysLabel,
  daysWithoutNews,
  groupByColumn,
  interviewIsPast,
  interviewLabel,
  isInterviewColumn,
  isStalled,
  mergeBoard,
  needsInterviewDate,
  OPEN_COLUMNS,
  patchForColumn,
  patchForRemoval,
  stalledLabel,
  TO_APPLY,
  toInputValue,
} from '../applicationsUtils.js';

const ad = (id, extra = {}) => ({ id, title: `Annuncio ${id}`, saved: false, dismissed: false, applicationStatus: null, ...extra });

describe('colonne della bacheca', () => {
  it('sono sette, con «Da candidare» per prima e «Nessuna risposta» in fondo', () => {
    expect(BOARD_COLUMNS).toEqual(['TO_APPLY', 'APPLIED', 'INTERVIEW_HR', 'INTERVIEW_TECH', 'OFFER', 'REJECTED', 'NO_REPLY']);
    expect(COLUMN_LABEL.INTERVIEW_TECH).toBe('Colloquio tecnico');
    expect(COLUMN_LABEL.TO_APPLY).toBe('Da candidare');
  });
});

describe('columnOf', () => {
  it('uno stato della candidatura decide la colonna, anche se l\'annuncio è salvato', () => {
    expect(columnOf(ad(1, { applicationStatus: 'OFFER', saved: true }))).toBe('OFFER');
  });
  it('un annuncio salvato senza candidatura è «Da candidare»', () => {
    expect(columnOf(ad(1, { saved: true }))).toBe(TO_APPLY);
  });
  it('un annuncio né salvato né candidato non è nella bacheca', () => {
    expect(columnOf(ad(1))).toBeNull();
  });
  it('uno scartato non compare', () => {
    expect(columnOf(ad(1, { saved: true, dismissed: true }))).toBeNull();
  });
  it('il vecchio nome INTERVIEW finisce in «Colloquio HR»', () => {
    expect(columnOf(ad(1, { applicationStatus: 'INTERVIEW' }))).toBe('INTERVIEW_HR');
  });
  it('uno stato sconosciuto non rompe la pagina', () => {
    expect(columnOf(ad(1, { applicationStatus: 'ALTRO' }))).toBeNull();
  });
});

describe('patchForColumn e patchForRemoval', () => {
  it('«Da candidare» toglie lo stato e tiene l\'annuncio salvato', () => {
    expect(patchForColumn(TO_APPLY)).toEqual({ applicationStatus: '', saved: true });
  });
  it('le altre colonne impostano lo stato', () => {
    expect(patchForColumn('INTERVIEW_TECH')).toEqual({ applicationStatus: 'INTERVIEW_TECH' });
  });
  it('una colonna inesistente è un errore', () => {
    expect(() => patchForColumn('XYZ')).toThrow();
  });
  it('togliere una scheda «Da candidare» la toglie dai salvati, altrimenti toglie solo la candidatura', () => {
    expect(patchForRemoval(ad(1, { saved: true }))).toEqual({ saved: false });
    expect(patchForRemoval(ad(2, { applicationStatus: 'APPLIED', saved: true }))).toEqual({ applicationStatus: '' });
  });
});

describe('mergeBoard e applyUpdate', () => {
  it('unisce candidature e salvati senza doppioni e scarta ciò che non ha colonna', () => {
    const applied = [ad(1, { applicationStatus: 'APPLIED', saved: true })];
    const saved = [ad(1, { applicationStatus: 'APPLIED', saved: true }), ad(2, { saved: true }), ad(3)];
    expect(mergeBoard(applied, saved).map((a) => a.id)).toEqual([1, 2]);
  });
  it('un annuncio aggiornato prende il suo posto nella lista', () => {
    const list = [ad(1, { saved: true }), ad(2, { saved: true })];
    const next = applyUpdate(list, ad(1, { applicationStatus: 'OFFER' }));
    expect(next.map((a) => a.id)).toEqual([1, 2]);
    expect(next[0].applicationStatus).toBe('OFFER');
  });
  it('se non appartiene più alla bacheca viene tolto', () => {
    const list = [ad(1, { saved: true }), ad(2, { saved: true })];
    expect(applyUpdate(list, ad(1, { saved: false })).map((a) => a.id)).toEqual([2]);
  });
});

describe('groupByColumn', () => {
  it('mette ogni scheda nella sua colonna, la più recente in alto', () => {
    const list = [
      ad(1, { applicationStatus: 'APPLIED', statusChangedAt: '2026-12-01T10:00:00' }),
      ad(2, { applicationStatus: 'APPLIED', statusChangedAt: '2026-12-10T10:00:00' }),
      ad(3, { saved: true }),
      ad(4, { applicationStatus: 'NO_REPLY', statusChangedAt: '2026-11-01T10:00:00' }),
    ];
    const g = groupByColumn(list);
    expect(g.APPLIED.map((a) => a.id)).toEqual([2, 1]);
    expect(g.TO_APPLY.map((a) => a.id)).toEqual([3]);
    expect(g.NO_REPLY.map((a) => a.id)).toEqual([4]);
    expect(g.OFFER).toEqual([]);
  });
});

describe('daysInColumn', () => {
  const now = new Date('2026-12-14T12:00:00').getTime();
  it('conta i giorni interi dall\'ultimo cambio di stato', () => {
    expect(daysInColumn(ad(1, { applicationStatus: 'APPLIED', statusChangedAt: '2026-12-11T09:00:00' }), now)).toBe(3);
    expect(daysInColumn(ad(1, { applicationStatus: 'APPLIED', statusChangedAt: '2026-12-14T08:00:00' }), now)).toBe(0);
  });
  it('ripiega sulla data di candidatura e non si ferma sulle date mancanti', () => {
    expect(daysInColumn(ad(1, { applicationStatus: 'APPLIED', appliedAt: '2026-12-04T12:00:00' }), now)).toBe(10);
    expect(daysInColumn(ad(1, { applicationStatus: 'APPLIED' }), now)).toBeNull();
  });
  it('per «Da candidare» non c\'è un conteggio', () => {
    expect(daysInColumn(ad(1, { saved: true }), now)).toBeNull();
  });
  it('non va mai sotto zero', () => {
    expect(daysInColumn(ad(1, { applicationStatus: 'APPLIED', statusChangedAt: '2026-12-20T12:00:00' }), now)).toBe(0);
  });
  it('le etichette sono al singolare e al plurale', () => {
    expect(daysLabel(0)).toBe('da oggi');
    expect(daysLabel(1)).toBe('da 1 giorno');
    expect(daysLabel(5)).toBe('da 5 giorni');
    expect(daysLabel(null)).toBe('');
  });
});

describe('Fase 10: colloqui e schede ferme', () => {
  const DAY = 24 * 60 * 60 * 1000;
  const NOW = new Date('2026-12-14T12:00:00').getTime();
  const iso = (daysAgo) => new Date(NOW - daysAgo * DAY).toISOString();
  const card = (over = {}) => ({ id: 1, saved: true, applicationStatus: 'APPLIED', statusChangedAt: iso(40), ...over });

  it('riconosce le colonne dei colloqui e quelle aperte', () => {
    expect(isInterviewColumn('INTERVIEW_HR')).toBe(true);
    expect(isInterviewColumn('INTERVIEW_TECH')).toBe(true);
    expect(isInterviewColumn('APPLIED')).toBe(false);
    expect(OPEN_COLUMNS).toEqual(['APPLIED', 'INTERVIEW_HR', 'INTERVIEW_TECH']);
  });

  it('una scheda in colloquio senza data la richiede, con la data no', () => {
    expect(needsInterviewDate(card({ applicationStatus: 'INTERVIEW_HR' }))).toBe(true);
    expect(needsInterviewDate(card({ applicationStatus: 'INTERVIEW_TECH', interviewAt: '2026-12-20T10:30:00' }))).toBe(false);
    expect(needsInterviewDate(card({ applicationStatus: 'APPLIED' }))).toBe(false);
    expect(needsInterviewDate(card({ applicationStatus: 'INTERVIEW' }))).toBe(true); // vecchio nome dello stato
  });

  it('prepara il valore per il campo data e ora e scrive la data in italiano', () => {
    expect(toInputValue('2026-12-20T10:30:00')).toBe('2026-12-20T10:30');
    expect(toInputValue(null)).toBe('');
    expect(interviewLabel({})).toBe('');
    expect(interviewLabel({ interviewAt: '2026-12-20T10:30:00' })).toMatch(/20/);
    expect(interviewLabel({ interviewAt: '2026-12-20T10:30:00' })).toMatch(/10[:.]30/);
    expect(interviewLabel({ interviewAt: 'non-una-data' })).toBe('');
  });

  it('un colloquio è passato solo se la data è prima di adesso', () => {
    expect(interviewIsPast({ interviewAt: '2026-12-10T10:00:00' }, NOW)).toBe(true);
    expect(interviewIsPast({ interviewAt: '2026-12-20T10:00:00' }, NOW)).toBe(false);
    expect(interviewIsPast({}, NOW)).toBe(false);
  });

  it('una candidatura è ferma solo oltre la soglia, e solo se ancora aperta', () => {
    expect(isStalled(card(), 30, NOW)).toBe(true);
    expect(isStalled(card({ statusChangedAt: iso(29) }), 30, NOW)).toBe(false);
    expect(isStalled(card({ statusChangedAt: iso(30) }), 30, NOW)).toBe(false); // esattamente 30 giorni: non ancora oltre
    for (const status of ['OFFER', 'REJECTED', 'NO_REPLY']) {
      expect(isStalled(card({ applicationStatus: status }), 30, NOW)).toBe(false);
    }
    expect(isStalled(card({ applicationStatus: null, saved: true }), 30, NOW)).toBe(false); // «Da candidare»
  });

  it('con soglia 0 l\'avviso è spento e la soglia scelta dall\'utente vale', () => {
    expect(isStalled(card(), 0, NOW)).toBe(false);
    expect(isStalled(card({ statusChangedAt: iso(10) }), 7, NOW)).toBe(true);
    expect(isStalled(card({ statusChangedAt: iso(10) }), 14, NOW)).toBe(false);
  });

  it('«ancora in corso» azzera il conteggio e un colloquio futuro non è fermo', () => {
    const reviewed = card({ reviewAt: iso(2) });
    expect(isStalled(reviewed, 30, NOW)).toBe(false);
    expect(daysWithoutNews(reviewed, NOW)).toBe(2);
    const future = card({ applicationStatus: 'INTERVIEW_HR', interviewAt: '2026-12-20T10:00:00' });
    expect(isStalled(future, 30, NOW)).toBe(false);
    const past = card({ applicationStatus: 'INTERVIEW_HR', interviewAt: '2026-12-01T10:00:00' });
    expect(isStalled(past, 30, NOW)).toBe(true);
  });

  it('i giorni senza novità partono dall\'ultimo cambio di stato o dalla conferma più recente', () => {
    expect(daysWithoutNews(card(), NOW)).toBe(40);
    expect(daysWithoutNews(card({ statusChangedAt: null, appliedAt: iso(12) }), NOW)).toBe(12);
    expect(daysWithoutNews({ id: 1, saved: true }, NOW)).toBeNull();
    expect(stalledLabel(1)).toBe('Senza novità da 1 giorno');
    expect(stalledLabel(45)).toBe('Senza novità da 45 giorni');
  });
});
