/** Testi e piccole funzioni della valutazione CV/annuncio. Nessun punteggio unico: solo conteggi verificabili. */

export const REQUIREMENT_STATUS = {
  COVERED: 'Nel CV',
  IN_PROFILE: 'Solo nel profilo',
  MISSING: 'Non trovato',
};

export const REQUIREMENT_TYPE = { MUST: 'Richiesto', NICE: 'Gradito' };

export const CHECK_STATUS = { OK: 'A posto', WARN: 'Attenzione', FAIL: 'Problema' };

export const SUGGESTION_KIND = {
  READABILITY_FAIL: 'Leggibilità',
  MISSING_MUST: 'Requisito mancante',
  IN_PROFILE: 'Solo nel profilo',
  READABILITY_WARN: 'Leggibilità',
  MISSING_NICE: 'Requisito gradito',
};

/** "2 su 4 requisiti richiesti compaiono nel CV (1 solo nel profilo)". */
export function mustLine(summary) {
  if (!summary || !summary.mustTotal) return 'Nessun requisito obbligatorio individuato.';
  const base = `${summary.mustCovered} su ${summary.mustTotal} requisiti richiesti compaiono nel CV`;
  return summary.mustInProfile > 0 ? `${base} (${summary.mustInProfile} solo nel profilo)` : base;
}

export function niceLine(summary) {
  if (!summary || !summary.niceTotal) return 'Nessun requisito gradito individuato.';
  const base = `${summary.niceCovered} su ${summary.niceTotal} requisiti graditi compaiono nel CV`;
  return summary.niceInProfile > 0 ? `${base} (${summary.niceInProfile} solo nel profilo)` : base;
}

export function readabilityLine(report) {
  if (!report) return '';
  if (report.fail === 0 && report.warn === 0) return 'Nessun problema di leggibilità rilevato';
  const parts = [];
  if (report.fail > 0) parts.push(report.fail === 1 ? '1 problema' : `${report.fail} problemi`);
  if (report.warn > 0) parts.push(report.warn === 1 ? '1 avviso' : `${report.warn} avvisi`);
  return `Leggibilità: ${parts.join(' e ')}`;
}

/** Riga dell'elenco: conteggi senza dettaglio. */
export function listLine(ev) {
  const must = ev.mustTotal ? `${ev.mustCovered}/${ev.mustTotal} richiesti` : 'nessun requisito richiesto';
  const nice = ev.niceTotal ? ` · ${ev.niceCovered}/${ev.niceTotal} graditi` : '';
  return `${must}${nice}`;
}
