/** Voci separate da virgola o a capo -> elenco senza vuoti né doppioni (maiuscole ignorate). */
export function splitList(text) {
  const seen = new Set();
  const out = [];
  for (const raw of String(text ?? '').split(/[,\n]/)) {
    const t = raw.replace(/\s+/g, ' ').trim();
    if (t && !seen.has(t.toLowerCase())) {
      seen.add(t.toLowerCase());
      out.push(t);
    }
  }
  return out;
}

export function listToText(list) {
  return (list ?? []).join(', ');
}

/** Massimo di alias per competenza (come nel server). */
export const MAX_ALIASES = 6;

/**
 * Aggiunge un alias alla competenza `skill` nel testo delle competenze del modulo («Power BI» + «PowerBI» →
 * «Power BI | PowerBI»). Restituisce il nuovo testo, o null se la competenza non c'è più nel modulo, l'alias c'è già
 * o gli alias sono già al massimo.
 */
export function addAlias(text, skill, alias) {
  const items = splitList(text);
  const key = (v) => v.trim().toLowerCase();
  const idx = items.findIndex((it) => key(it.split('|')[0]) === key(skill));
  if (idx < 0) return null;
  const parts = items[idx].split('|').map((p) => p.trim()).filter(Boolean);
  if (parts.slice(1).some((p) => key(p) === key(alias)) || key(parts[0]) === key(alias)) return null;
  if (parts.length - 1 >= MAX_ALIASES) return null;
  items[idx] = [...parts, alias.trim()].join(' | ');
  return listToText(items);
}

export function formatSize(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export const MAX_CV_BYTES = 5 * 1024 * 1024;

/** Controllo prima dell'invio, per dare subito un messaggio chiaro; il server ripete tutti i controlli. */
export function cvFileProblem(file) {
  if (!file) return 'Seleziona un file';
  const name = file.name.toLowerCase();
  if (!name.endsWith('.pdf') && !name.endsWith('.docx')) return 'Sono ammessi solo file PDF e DOCX';
  if (file.size === 0) return 'Il file è vuoto';
  if (file.size > MAX_CV_BYTES) return `Il file è di ${formatSize(file.size)}: il massimo è 5 MB`;
  return null;
}
