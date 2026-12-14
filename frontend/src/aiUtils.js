/** Stato delle funzioni con IA (da /api/ai/status): si possono usare solo se attive, con consenso, entro quota e budget. */
export function aiBlockedReason(status) {
  if (!status) return 'Verifica dello stato in corso…';
  if (!status.available) return status.unavailableReason || "Le funzioni con IA non sono attive su questo portale";
  if (status.consentRequired && !status.consentGranted) return 'Per usarle devi prima dare il consenso all\'invio del testo al servizio di IA';
  if (status.budgetExhausted) return 'Il budget mensile per l\'IA è esaurito';
  if (status.dailyUsed >= status.dailyLimit) return `Hai usato tutte le ${status.dailyLimit} richieste di oggi`;
  return null;
}

export function aiReady(status) {
  return aiBlockedReason(status) === null;
}

export function wordCount(text) {
  const t = String(text ?? '').trim();
  return t ? t.split(/\s+/).length : 0;
}

/** Nome del file scaricabile: solo lettere, cifre e trattini. */
export function letterFileName(letter) {
  const base = [letter?.adCompany, letter?.adTitle]
    .filter(Boolean)
    .join(' ')
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 60);
  const prefix = { FOLLOW_UP: 'sollecito', THANK_YOU: 'ringraziamento' }[letter?.kind] ?? 'lettera';
  return `${prefix}-${base || 'presentazione'}.txt`;
}

export const LETTER_LANGUAGES = { it: 'Italiano', en: 'Inglese' };
export const LETTER_KINDS = { COVER: 'Lettera di presentazione', FOLLOW_UP: 'Sollecito', THANK_YOU: 'Ringraziamento dopo il colloquio' };
export const LETTER_TONES = { FORMAL: 'Formale e sobrio', DIRECT: 'Diretto e concreto', WARM: 'Cordiale ma professionale' };
