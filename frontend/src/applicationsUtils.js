import { APPLICATION_STATUS } from './labels.js';

/**
 * «Da candidare» non è uno stato salvato: sono gli annunci salvati che non hanno ancora una candidatura.
 * Tutte le altre colonne corrispondono a uno stato della candidatura.
 */
export const TO_APPLY = 'TO_APPLY';

/** Colonne della bacheca, nell'ordine in cui compaiono. */
export const BOARD_COLUMNS = [TO_APPLY, ...Object.keys(APPLICATION_STATUS)];

export const COLUMN_LABEL = { [TO_APPLY]: 'Da candidare', ...APPLICATION_STATUS };

/** Voce del menu «sposta» che toglie la scheda dalla bacheca. */
export const REMOVE = 'REMOVE';

const DAY_MS = 24 * 60 * 60 * 1000;

/** Colonna in cui sta un annuncio, oppure null se non appartiene alla bacheca. */
export function columnOf(ad) {
  if (!ad || ad.dismissed) return null;
  if (ad.applicationStatus) {
    // «INTERVIEW» è il nome che aveva lo stato prima della Fase 9
    const status = ad.applicationStatus === 'INTERVIEW' ? 'INTERVIEW_HR' : ad.applicationStatus;
    return status in APPLICATION_STATUS ? status : null;
  }
  return ad.saved ? TO_APPLY : null;
}

/** Modifica da inviare al server per mettere un annuncio in una colonna. */
export function patchForColumn(column) {
  if (column === TO_APPLY) return { applicationStatus: '', saved: true };
  if (column in APPLICATION_STATUS) return { applicationStatus: column };
  throw new Error(`Colonna non valida: ${column}`);
}

/** Modifica che toglie la scheda dalla bacheca: dai salvati se è «Da candidare», altrimenti la sola candidatura. */
export function patchForRemoval(ad) {
  return columnOf(ad) === TO_APPLY ? { saved: false } : { applicationStatus: '' };
}

/** Unisce candidature e salvati (senza doppioni) tenendo solo le schede che hanno una colonna. */
export function mergeBoard(applied = [], saved = []) {
  const byId = new Map();
  for (const ad of [...applied, ...saved]) {
    if (columnOf(ad) && !byId.has(ad.id)) byId.set(ad.id, ad);
  }
  return [...byId.values()];
}

/** Sostituisce l'annuncio aggiornato; se non appartiene più alla bacheca lo toglie. */
export function applyUpdate(list, updated) {
  const rest = list.filter((a) => a.id !== updated.id);
  if (!columnOf(updated)) return rest;
  const index = list.findIndex((a) => a.id === updated.id);
  if (index < 0) return [updated, ...rest];
  return [...rest.slice(0, index), updated, ...rest.slice(index)];
}

/** Data da cui la scheda sta nella colonna: ultimo cambio di stato, poi candidatura, poi primo ritrovamento. */
export function columnSince(ad) {
  return ad.statusChangedAt || ad.appliedAt || null;
}

/** Schede per colonna, dalla più recente alla meno recente. */
export function groupByColumn(list) {
  const groups = Object.fromEntries(BOARD_COLUMNS.map((c) => [c, []]));
  for (const ad of list) {
    const column = columnOf(ad);
    if (column) groups[column].push(ad);
  }
  const stamp = (ad) => new Date(columnSince(ad) || ad.firstFoundAt || 0).getTime();
  for (const column of BOARD_COLUMNS) groups[column].sort((a, b) => stamp(b) - stamp(a));
  return groups;
}

/** Giorni interi trascorsi dal cambio di stato, oppure null se non si può dire. */
export function daysInColumn(ad, now = Date.now()) {
  if (columnOf(ad) === TO_APPLY) return null;
  const since = columnSince(ad);
  if (!since) return null;
  const days = Math.floor((now - new Date(since).getTime()) / DAY_MS);
  return days < 0 ? 0 : days;
}

export function daysLabel(days) {
  if (days === null) return '';
  if (days === 0) return 'da oggi';
  return days === 1 ? 'da 1 giorno' : `da ${days} giorni`;
}

// ---------------------------------------------------------------- Fase 10: colloqui e schede ferme

/** Colonne in cui ha senso una data di colloquio. */
export const INTERVIEW_COLUMNS = ['INTERVIEW_HR', 'INTERVIEW_TECH'];
/** Candidature ancora aperte: quelle che possono risultare «ferme». */
export const OPEN_COLUMNS = ['APPLIED', ...INTERVIEW_COLUMNS];
/** Soglia predefinita dei giorni senza novità (la stessa del server). */
export const DEFAULT_STALLED_DAYS = 30;

export function isInterviewColumn(column) {
  return INTERVIEW_COLUMNS.includes(column);
}

/** Valore per un campo «datetime-local» (senza secondi); '' se la data manca. */
export function toInputValue(iso) {
  return iso ? String(iso).slice(0, 16) : '';
}

/** Data e ora del colloquio, in italiano, oppure '' se non è stata impostata. */
export function interviewLabel(ad) {
  if (!ad?.interviewAt) return '';
  const d = new Date(ad.interviewAt);
  if (Number.isNaN(d.getTime())) return '';
  return d.toLocaleString('it-IT', { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
}

/** true se il colloquio ha una data già passata (il portale la tratta come ora locale, senza fuso). */
export function interviewIsPast(ad, now = Date.now()) {
  return Boolean(ad?.interviewAt) && new Date(ad.interviewAt).getTime() < now;
}

/** Una scheda in Colloquio senza data: il portale la chiede appena la scheda arriva nella colonna. */
export function needsInterviewDate(ad) {
  return isInterviewColumn(columnOf(ad)) && !ad.interviewAt;
}

/** Ultima novità: l'ultimo cambio di stato oppure l'ultima conferma «ancora in corso», se più recente. */
export function lastActivity(ad) {
  const times = [columnSince(ad), ad?.reviewAt].filter(Boolean).map((t) => new Date(t).getTime());
  return times.length ? Math.max(...times) : null;
}

/** Giorni senza novità, oppure null se non si può dire. */
export function daysWithoutNews(ad, now = Date.now()) {
  const last = lastActivity(ad);
  if (last === null) return null;
  return Math.max(0, Math.floor((now - last) / DAY_MS));
}

/**
 * Candidatura aperta e ferma da più di {@code stalledDays} giorni. Con 0 l'avviso è spento; un colloquio ancora da fare
 * non è «fermo». Stessa regola del server, che manda la notifica.
 */
export function isStalled(ad, stalledDays = DEFAULT_STALLED_DAYS, now = Date.now()) {
  if (!stalledDays || stalledDays <= 0) return false;
  if (!OPEN_COLUMNS.includes(columnOf(ad))) return false;
  if (ad.interviewAt && new Date(ad.interviewAt).getTime() >= now) return false;
  const last = lastActivity(ad);
  return last !== null && now - last > stalledDays * DAY_MS;
}

export function stalledLabel(days) {
  return days === 1 ? 'Senza novità da 1 giorno' : `Senza novità da ${days} giorni`;
}
