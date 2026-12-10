import { describe, expect, it } from 'vitest';
import { DEFAULT_WEIGHTS, aucVerdict, formatAuc, formatCost, formatPoints, hasActiveWeight, notRankedLine, roundsLeft, scoreBasis, scoreTone, semanticProgress, weightLabel } from '../rankUtils.js';

describe('punteggio e spiegazione', () => {
  it('colora il punteggio per fasce e non inventa un colore se manca', () => {
    expect(scoreTone(100)).toBe('high');
    expect(scoreTone(70)).toBe('high');
    expect(scoreTone(69)).toBe('mid');
    expect(scoreTone(40)).toBe('mid');
    expect(scoreTone(39)).toBe('low');
    expect(scoreTone(0)).toBe('low');
    expect(scoreTone(null)).toBe('none');
  });

  it('dice su quanti criteri si basa il punteggio', () => {
    expect(scoreBasis({ score: 80, evaluated: 5, active: 5 })).toBe('Calcolato su tutti i 5 criteri attivi.');
    expect(scoreBasis({ score: 80, evaluated: 1, active: 1 })).toBe('Calcolato su 1 criterio.');
    expect(scoreBasis({ score: 60, evaluated: 3, active: 5 })).toMatch(/3 dei 5 criteri attivi.*non contano/);
    expect(scoreBasis({ score: null, evaluated: 0, active: 4 })).toMatch(/Nessun criterio attivo/);
    expect(scoreBasis(null)).toBe('');
  });

  it('formatta i punti con la virgola e il segno', () => {
    expect(formatPoints(12.34)).toBe('+12,3');
    expect(formatPoints(0)).toBe('+0,0');
    expect(formatPoints(null)).toBe('–');
  });
});

describe('impostazioni', () => {
  it('etichette dei pesi da 0 a 5', () => {
    expect(weightLabel(0)).toBe('Escluso');
    expect(weightLabel(5)).toBe('Fondamentale');
  });
  it('almeno un peso maggiore di zero', () => {
    expect(hasActiveWeight(DEFAULT_WEIGHTS)).toBe(true);
    expect(hasActiveWeight({ A: 0, B: '0' })).toBe(false);
    expect(hasActiveWeight({ A: 0, B: 2 })).toBe(true);
  });
  it('avvisa quando non tutti gli annunci sono stati classificati', () => {
    expect(notRankedLine({ totalItems: 1000, notRanked: 250 })).toMatch(/1000 annunci più recenti.*250/);
    expect(notRankedLine({ totalItems: 10, notRanked: 0 })).toBe('');
    expect(notRankedLine(null)).toBe('');
  });
});

describe('affinità semantica', () => {
  it('parte spenta tra i pesi predefiniti', () => {
    expect(DEFAULT_WEIGHTS.SEMANTIC).toBe(0);
  });

  it('legge l\'AUC con soglie prudenti', () => {
    expect(aucVerdict(null)).toBe('non calcolabile');
    expect(aucVerdict(0.5)).toMatch(/sorte/);
    expect(aucVerdict(0.6)).toMatch(/debole/);
    expect(aucVerdict(0.7)).toMatch(/discreta/);
    expect(aucVerdict(0.9)).toMatch(/buona/);
    expect(formatAuc(0.731)).toBe('0,73');
    expect(formatAuc(null)).toBe('–');
  });

  it('formatta il costo con precisione utile', () => {
    expect(formatCost(null)).toBe('–');
    expect(formatCost(0)).toBe('0 $');
    expect(formatCost(0.0000004)).toBe('meno di 0,001 $');
    expect(formatCost(0.0345)).toBe('0,035 $');
  });

  it('descrive l\'avanzamento e i giri che restano', () => {
    expect(semanticProgress(null)).toBe('');
    expect(semanticProgress({ adsTotal: 0, adsReady: 0, adsPending: 0 })).toMatch(/Non ci sono/);
    expect(semanticProgress({ adsTotal: 8, adsReady: 8, adsPending: 0 })).toBe("Tutti i 8 annunci hanno l'affinità calcolata.");
    expect(semanticProgress({ adsTotal: 40, adsReady: 12, adsPending: 28 })).toBe("12 annunci su 40 hanno l'affinità calcolata; ne mancano 28.");
    expect(roundsLeft(28, 10)).toBe(3);
    expect(roundsLeft(0, 10)).toBe(0);
    expect(roundsLeft(5, 0)).toBe(0);
  });
});
