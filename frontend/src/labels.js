// Etichette in italiano dei valori restituiti dal backend

export const REMOTE_OPTIONS = {
  ANY: 'In sede e da remoto',
  REMOTE_ONLY: 'Solo da remoto',
  NO_REMOTE: 'Solo in sede',
};

export const CONTRACT_TYPES = {
  PERMANENT: 'Tempo indeterminato',
  FIXED_TERM: 'Tempo determinato',
  INTERNSHIP: 'Stage / Tirocinio',
  APPRENTICESHIP: 'Apprendistato',
  FREELANCE: 'Partita IVA / Freelance',
};

export const EXPERIENCE_LEVELS = {
  JUNIOR: 'Junior',
  MID: 'Intermedio',
  SENIOR: 'Senior',
  LEAD: 'Responsabile / Lead',
};

export const FREQUENCIES = {
  HOURLY: 'Ogni ora',
  EVERY_6_HOURS: 'Ogni 6 ore',
  EVERY_12_HOURS: 'Ogni 12 ore',
  DAILY: 'Una volta al giorno',
};

export function locationLabel(robot) {
  const parts = [];
  if (robot.province) parts.push(`${robot.province.name} (${robot.province.code})`);
  else if (robot.region) parts.push(robot.region.name);
  if (robot.country) parts.push(robot.country.name);
  const where = parts.length ? parts.join(', ') : 'Ovunque';
  if (robot.remoteOption === 'REMOTE_ONLY') return robot.country ? `Da remoto · ${where}` : 'Solo da remoto';
  if (robot.remoteOption === 'ANY') return `${where} · anche da remoto`;
  return where;
}

export function formatDateTime(value) {
  if (!value) return '—';
  return new Date(value).toLocaleString('it-IT', { dateStyle: 'short', timeStyle: 'short' });
}

export const RUN_STATUS = {
  RUNNING: 'In corso',
  SUCCESS: 'Completata',
  PARTIAL: 'Completata con errori',
  FAILED: 'Fallita',
  SKIPPED: 'Nessuna fonte eseguita',
};

export const SOURCE_RUN_STATUS = {
  SUCCESS: 'OK',
  FAILED: 'Errore',
  SKIPPED: 'Saltata',
};

export const SOURCE_LABELS = {
  ADZUNA: 'Adzuna',
  JOOBLE: 'Jooble',
  REMOTIVE: 'Remotive',
  ARBEITNOW: 'Arbeitnow',
  SITES: 'Siti da monitorare',
  SUBITO: 'Subito.it',
  LINKEDIN: 'LinkedIn',
  SITE: 'Siti monitorati',
};

export function formatDuration(ms) {
  if (!ms) return '—';
  return ms < 1000 ? `${ms} ms` : `${(ms / 1000).toFixed(1)} s`;
}

export function formatDate(value) {
  if (!value) return '—';
  return new Date(value).toLocaleDateString('it-IT', { day: 'numeric', month: 'short', year: 'numeric' });
}

/** Stati della candidatura, nell'ordine delle colonne della pagina Candidature (esclusa «Da candidare», che non è uno stato). */
export const APPLICATION_STATUS = {
  APPLIED: 'Candidato',
  INTERVIEW_HR: 'Colloquio HR',
  INTERVIEW_TECH: 'Colloquio tecnico',
  OFFER: 'Offerta',
  REJECTED: 'Rifiutato',
  NO_REPLY: 'Nessuna risposta',
};
