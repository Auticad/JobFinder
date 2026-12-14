import { describe, expect, it } from 'vitest';
import { aiBlockedReason, aiReady, letterFileName, wordCount } from '../aiUtils.js';

const ok = { available: true, consentRequired: true, consentGranted: true, budgetExhausted: false, dailyUsed: 1, dailyLimit: 20 };

describe('aiBlockedReason / aiReady', () => {
  it('è pronto con consenso, quota e budget', () => {
    expect(aiBlockedReason(ok)).toBeNull();
    expect(aiReady(ok)).toBe(true);
  });
  it('senza stato non è pronto', () => {
    expect(aiReady(null)).toBe(false);
  });
  it('spento sul portale', () => {
    const s = { ...ok, available: false, unavailableReason: 'La chiave non è configurata' };
    expect(aiBlockedReason(s)).toBe('La chiave non è configurata');
    expect(aiReady(s)).toBe(false);
  });
  it('serve il consenso quando il testo esce dal portale', () => {
    expect(aiBlockedReason({ ...ok, consentGranted: false })).toMatch(/consenso/);
  });
  it('il consenso non serve se il provider non è esterno', () => {
    expect(aiReady({ ...ok, consentRequired: false, consentGranted: false })).toBe(true);
  });
  it('budget e quota esauriti', () => {
    expect(aiBlockedReason({ ...ok, budgetExhausted: true })).toMatch(/budget/);
    expect(aiBlockedReason({ ...ok, dailyUsed: 20 })).toMatch(/20 richieste/);
  });
});

describe('wordCount', () => {
  it('conta le parole e ignora gli spazi', () => {
    expect(wordCount('  una   lettera\ndi  prova ')).toBe(4);
    expect(wordCount('')).toBe(0);
    expect(wordCount(null)).toBe(0);
  });
});

describe('letterFileName', () => {
  it('usa azienda e titolo senza accenti né simboli', () => {
    expect(letterFileName({ adCompany: 'Società Più', adTitle: 'Dev Java / Spring!' })).toBe('lettera-societa-piu-dev-java-spring.txt');
  });
  it('ha un nome di riserva', () => {
    expect(letterFileName({})).toBe('lettera-presentazione.txt');
    expect(letterFileName(null)).toBe('lettera-presentazione.txt');
    expect(letterFileName({ adCompany: 'Acme', kind: 'FOLLOW_UP' })).toBe('sollecito-acme.txt');
    expect(letterFileName({ adCompany: 'Acme', kind: 'THANK_YOU' })).toBe('ringraziamento-acme.txt');
    expect(letterFileName({ adCompany: 'Acme', kind: 'COVER' })).toBe('lettera-acme.txt');
  });
  it('limita la lunghezza', () => {
    expect(letterFileName({ adTitle: 'x'.repeat(300) }).length).toBeLessThanOrEqual(72);
  });
});
