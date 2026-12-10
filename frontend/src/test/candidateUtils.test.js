import { describe, expect, it } from 'vitest';
import { addAlias, cvFileProblem, formatSize, listToText, MAX_CV_BYTES, splitList } from '../candidateUtils.js';

describe('splitList', () => {
  it('separa per virgola o a capo, toglie vuoti e doppioni', () => {
    expect(splitList(' Java, java ,Spring  Boot\n\nSQL,, ')).toEqual(['Java', 'Spring Boot', 'SQL']);
  });
  it('lascia intatti gli alias scritti dopo la barra verticale', () => {
    expect(splitList('Power BI | PowerBI |  Microsoft Power BI, SQL')).toEqual(['Power BI | PowerBI | Microsoft Power BI', 'SQL']);
    expect(listToText(splitList('Java|JDK'))).toBe('Java|JDK');
  });
  it('gestisce valori mancanti', () => {
    expect(splitList(undefined)).toEqual([]);
    expect(splitList('')).toEqual([]);
  });
  it('listToText è l\'inverso per l\'uso nel modulo', () => {
    expect(listToText(['A', 'B'])).toBe('A, B');
    expect(listToText(null)).toBe('');
  });
});

describe('cvFileProblem', () => {
  const file = (name, size) => ({ name, size });
  it('accetta PDF e DOCX entro il limite, anche con maiuscole', () => {
    expect(cvFileProblem(file('cv.pdf', 1000))).toBeNull();
    expect(cvFileProblem(file('CV.DOCX', MAX_CV_BYTES))).toBeNull();
  });
  it('rifiuta altri formati, file vuoti e troppo grandi', () => {
    expect(cvFileProblem(file('cv.doc', 1000))).toMatch(/PDF e DOCX/);
    expect(cvFileProblem(file('cv.pdf', 0))).toMatch(/vuoto/);
    expect(cvFileProblem(file('cv.pdf', MAX_CV_BYTES + 1))).toMatch(/massimo è 5 MB/);
    expect(cvFileProblem(undefined)).toMatch(/Seleziona/);
  });
});

describe('formatSize', () => {
  it('mostra byte, KB e MB', () => {
    expect(formatSize(500)).toBe('500 B');
    expect(formatSize(2048)).toBe('2 KB');
    expect(formatSize(3 * 1024 * 1024)).toBe('3.0 MB');
  });
});

describe('addAlias', () => {
  it('aggiunge l\'alias alla competenza giusta, anche se ha già degli alias', () => {
    expect(addAlias('Java, Power BI, SQL', 'Power BI', 'PowerBI')).toBe('Java, Power BI | PowerBI, SQL');
    expect(addAlias('Power BI | PowerBI', 'power bi', 'Microsoft Power BI')).toBe('Power BI | PowerBI | Microsoft Power BI');
  });
  it('non fa nulla se la competenza non c\'è più, l\'alias c\'è già o sono già al massimo', () => {
    expect(addAlias('Java', 'Power BI', 'PowerBI')).toBeNull();
    expect(addAlias('Power BI | powerbi', 'Power BI', 'PowerBI')).toBeNull();
    expect(addAlias('Java', 'Java', 'java')).toBeNull();
    expect(addAlias('X | a | b | c | d | e | f', 'X', 'g')).toBeNull();
  });
});
