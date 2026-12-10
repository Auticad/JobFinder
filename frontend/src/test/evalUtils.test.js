import { describe, expect, it } from 'vitest';
import { listLine, mustLine, niceLine, readabilityLine } from '../evalUtils.js';

const summary = { mustTotal: 4, mustCovered: 2, mustInProfile: 1, mustMissing: 1, niceTotal: 2, niceCovered: 1, niceInProfile: 0, niceMissing: 1 };

describe('conteggi della valutazione', () => {
  it('dice quanti requisiti richiesti compaiono nel CV, senza percentuali', () => {
    expect(mustLine(summary)).toBe('2 su 4 requisiti richiesti compaiono nel CV (1 solo nel profilo)');
    expect(mustLine({ ...summary, mustInProfile: 0 })).toBe('2 su 4 requisiti richiesti compaiono nel CV');
    expect(mustLine(summary)).not.toMatch(/%/);
  });
  it('gestisce i casi senza requisiti', () => {
    expect(mustLine({ ...summary, mustTotal: 0 })).toMatch(/Nessun requisito obbligatorio/);
    expect(niceLine({ ...summary, niceTotal: 0 })).toMatch(/Nessun requisito gradito/);
    expect(mustLine(null)).toMatch(/Nessun requisito/);
  });
  it('requisiti graditi', () => {
    expect(niceLine(summary)).toBe('1 su 2 requisiti graditi compaiono nel CV');
  });
});

describe('readabilityLine', () => {
  it('nessun problema', () => {
    expect(readabilityLine({ fail: 0, warn: 0 })).toMatch(/Nessun problema/);
  });
  it('singolare e plurale', () => {
    expect(readabilityLine({ fail: 1, warn: 0 })).toBe('Leggibilità: 1 problema');
    expect(readabilityLine({ fail: 2, warn: 3 })).toBe('Leggibilità: 2 problemi e 3 avvisi');
    expect(readabilityLine({ fail: 0, warn: 1 })).toBe('Leggibilità: 1 avviso');
  });
  it('senza report non scrive nulla', () => {
    expect(readabilityLine(null)).toBe('');
  });
});

describe('listLine', () => {
  it('riga dell\'elenco', () => {
    expect(listLine({ mustTotal: 4, mustCovered: 2, niceTotal: 2, niceCovered: 1 })).toBe('2/4 richiesti · 1/2 graditi');
    expect(listLine({ mustTotal: 0, mustCovered: 0, niceTotal: 0, niceCovered: 0 })).toBe('nessun requisito richiesto');
  });
});
