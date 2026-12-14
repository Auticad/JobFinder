import { describe, expect, it } from 'vitest';
import { generateProblem, parseCvBlocks, reportHasNotes, versionMeta } from '../cvVersionsUtils.js';

describe('parseCvBlocks', () => {
  it('riconosce nome, sezioni, elenchi e paragrafi', () => {
    const blocks = parseCvBlocks('# Mario Rossi\nmario@example.com\n\n\n## Esperienza\n- Java\n- SQL\n');
    expect(blocks.map((b) => b.type)).toEqual(['title', 'paragraph', 'blank', 'heading', 'bullet', 'bullet']);
    expect(blocks[0].text).toBe('Mario Rossi');
    expect(blocks[3].text).toBe('Esperienza');
  });

  it('non lascia righe vuote in coda e regge il testo vuoto', () => {
    expect(parseCvBlocks('ciao\n\n\n')).toEqual([{ type: 'paragraph', text: 'ciao' }]);
    expect(parseCvBlocks('')).toEqual([]);
    expect(parseCvBlocks(null)).toEqual([]);
  });

  it('un trattino senza spazio non è un elenco', () => {
    expect(parseCvBlocks('-Java')[0].type).toBe('paragraph');
  });
});

describe('generateProblem', () => {
  it('con un annuncio si può generare anche senza indicazioni', () => {
    expect(generateProblem({ adId: 5, notes: '' })).toBeNull();
  });
  it('senza annuncio servono le indicazioni', () => {
    expect(generateProblem({ adId: null, notes: '  ' })).toMatch(/Senza un annuncio/);
    expect(generateProblem({ adId: null, notes: 'taglio tecnico' })).toBeNull();
  });
  it('le indicazioni hanno un tetto', () => {
    expect(generateProblem({ adId: 1, notes: 'x'.repeat(501) })).toMatch(/troppo lunghe/);
  });
});

describe('versionMeta e reportHasNotes', () => {
  const fmt = () => '14 dic 2026';
  it('mostra azienda, origine, modifica e data', () => {
    expect(versionMeta({ adCompany: 'Acme', source: 'AI', edited: true, createdAt: 'x' }, fmt)).toBe("Acme · Adattato con l'IA · modificato da te · 14 dic 2026");
  });
  it('senza annuncio lo dice', () => {
    expect(versionMeta({ source: 'MANUAL', createdAt: 'x' }, fmt)).toBe('Senza annuncio · Scritto a mano · 14 dic 2026');
  });
  it('se l\'annuncio è stato eliminato non scrive «senza annuncio»', () => {
    expect(versionMeta({ adTitle: 'Dev', adCompany: null, source: 'AI', createdAt: 'x' }, fmt)).toBe("Adattato con l'IA · 14 dic 2026");
  });
  it('il rapporto è utile solo se contiene qualcosa', () => {
    expect(reportHasNotes(null)).toBe(false);
    expect(reportHasNotes({ changes: [], gaps: [], warnings: [] })).toBe(false);
    expect(reportHasNotes({ changes: [], gaps: ['K8s'], warnings: [] })).toBe(true);
  });
});
