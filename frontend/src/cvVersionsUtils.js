/**
 * Testo di un CV adattato: testo semplice con «# » per il nome, «## » per i titoli di sezione e «- » per gli elenchi.
 * La scomposizione in blocchi ripete quella del server, così l'anteprima mostra ciò che finirà nei file DOCX e PDF.
 */
export function parseCvBlocks(text) {
  const blocks = [];
  for (const raw of String(text ?? '').split('\n')) {
    const t = raw.trim();
    if (!t) {
      if (blocks.length && blocks[blocks.length - 1].type !== 'blank') blocks.push({ type: 'blank', text: '' });
    } else if (t.startsWith('## ')) blocks.push({ type: 'heading', text: t.slice(3).trim() });
    else if (t.startsWith('# ')) blocks.push({ type: 'title', text: t.slice(2).trim() });
    else if (t.startsWith('- ')) blocks.push({ type: 'bullet', text: t.slice(2).trim() });
    else blocks.push({ type: 'paragraph', text: t });
  }
  while (blocks.length && blocks[blocks.length - 1].type === 'blank') blocks.pop();
  return blocks;
}

export const CV_SOURCES = { AI: 'Adattato con l\'IA', MANUAL: 'Scritto a mano' };
export const CV_MAX_CHARS = 20000;
export const CV_NOTES_MAX = 500;

/** Perché non si può ancora generare: manca l'annuncio e anche le indicazioni. */
export function generateProblem({ adId, notes }) {
  if (!adId && !String(notes ?? '').trim()) return 'Senza un annuncio scrivi che cosa vuoi mettere in evidenza';
  if (String(notes ?? '').length > CV_NOTES_MAX) return `Le indicazioni sono troppo lunghe (massimo ${CV_NOTES_MAX} caratteri)`;
  return null;
}

/** Sottotitolo di una voce dell'elenco o dell'editor. */
export function versionMeta(v, formatDate) {
  return [
    v.adCompany || (v.adTitle ? null : 'Senza annuncio'),
    CV_SOURCES[v.source] ?? v.source,
    v.edited ? 'modificato da te' : null,
    formatDate(v.updatedAt ?? v.createdAt),
  ].filter(Boolean).join(' · ');
}

/** Una versione con qualcosa da guardare con più attenzione (numeri nuovi o requisiti non coperti). */
export function reportHasNotes(report) {
  return !!report && ((report.warnings?.length ?? 0) + (report.gaps?.length ?? 0) + (report.changes?.length ?? 0)) > 0;
}
