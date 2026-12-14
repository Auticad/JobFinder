const API_BASE = import.meta.env.VITE_API_URL ?? '';
const CSRF_COOKIE = 'XSRF-TOKEN';
const CSRF_HEADER = 'X-XSRF-TOKEN';
const UNSAFE_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

export class ApiError extends Error {
  constructor(message, status) {
    super(message);
    this.status = status;
  }
}

/**
 * La sessione sta in cookie HttpOnly che JavaScript non può leggere: il browser li invia da solo.
 * Qui si legge soltanto il cookie anti-CSRF (volutamente leggibile) per ripeterlo nell'intestazione
 * delle richieste che modificano dati.
 */
export function readCookie(name) {
  const found = document.cookie.split('; ').find((c) => c.startsWith(`${name}=`));
  return found ? decodeURIComponent(found.slice(name.length + 1)) : null;
}

function send(path, method, body) {
  const headers = {};
  // un FormData (caricamento di file) imposta da solo il tipo e il separatore: non si tocca
  const isForm = typeof FormData !== 'undefined' && body instanceof FormData;
  if (!isForm) headers['Content-Type'] = 'application/json';
  if (UNSAFE_METHODS.has(method)) {
    const csrf = readCookie(CSRF_COOKIE);
    if (csrf) headers[CSRF_HEADER] = csrf;
  }
  return fetch(`${API_BASE}${path}`, {
    method,
    headers,
    credentials: 'same-origin',
    body: body === undefined ? undefined : isForm ? body : JSON.stringify(body),
  });
}

// Un solo rinnovo alla volta: più richieste che scadono insieme condividono lo stesso tentativo
let renewal = null;
function renewSession() {
  if (!renewal) {
    renewal = send('/api/auth/refresh', 'POST')
      .then((res) => res.ok)
      .catch(() => false)
      .finally(() => {
        renewal = null;
      });
  }
  return renewal;
}

/**
 * @param auth richiede la sessione: con 401 si prova a rinnovarla una volta e si ripete la richiesta
 * @param redirectOnExpired con la sessione scaduta porta alla pagina di accesso (non per il controllo iniziale)
 */
export async function apiFetch(path, { method = 'GET', body, auth = true, redirectOnExpired = true } = {}) {
  let res;
  try {
    res = await send(path, method, body);
    if (res.status === 401 && auth && (await renewSession())) {
      res = await send(path, method, body);
    }
  } catch {
    throw new ApiError('Impossibile contattare il server', 0);
  }

  // Sessione scaduta e non rinnovabile: si torna al login
  if (res.status === 401 && auth) {
    if (redirectOnExpired && window.location.pathname !== '/login') window.location.assign('/login');
    throw new ApiError('Sessione scaduta, effettua di nuovo l\'accesso', 401);
  }

  const data = res.status === 204 ? null : await res.json().catch(() => null);
  // Password temporanea ancora da cambiare: si va alla pagina del cambio
  if (res.status === 403 && data?.code === 'PASSWORD_CHANGE_REQUIRED' && window.location.pathname !== '/change-password') {
    window.location.assign('/change-password');
  }
  if (!res.ok) {
    throw new ApiError(data?.message ?? `Errore ${res.status}`, res.status);
  }
  return data;
}

export const authApi = {
  login: (username, password) =>
    apiFetch('/api/auth/login', { method: 'POST', body: { username, password }, auth: false }),
  me: () => apiFetch('/api/auth/me', { redirectOnExpired: false }),
  logout: () => apiFetch('/api/auth/logout', { method: 'POST', auth: false }),
  changePassword: (currentPassword, newPassword) =>
    apiFetch('/api/auth/change-password', { method: 'POST', body: { currentPassword, newPassword } }),
  forgotPassword: (login) => apiFetch('/api/auth/forgot-password', { method: 'POST', body: { login }, auth: false }),
  checkReset: (token) => apiFetch(`/api/auth/reset-password/check?token=${encodeURIComponent(token)}`, { auth: false }),
  resetPassword: (token, newPassword) =>
    apiFetch('/api/auth/reset-password', { method: 'POST', body: { token, newPassword }, auth: false }),
};

export const profileApi = {
  update: (data) => apiFetch('/api/profile', { method: 'PUT', body: data }),
};

export const candidateApi = {
  profile: () => apiFetch('/api/candidate/profile'),
  saveProfile: (data) => apiFetch('/api/candidate/profile', { method: 'PUT', body: data }),
  cvs: () => apiFetch('/api/candidate/cv'),
  uploadCv: (file) => {
    const form = new FormData();
    form.append('file', file);
    return apiFetch('/api/candidate/cv', { method: 'POST', body: form });
  },
  cvText: (id) => apiFetch(`/api/candidate/cv/${id}/text`),
  cvFileUrl: (id) => `${API_BASE}/api/candidate/cv/${id}/file`,
  setCurrentCv: (id) => apiFetch(`/api/candidate/cv/${id}/current`, { method: 'PUT' }),
  deleteCv: (id) => apiFetch(`/api/candidate/cv/${id}`, { method: 'DELETE' }),
  deleteAll: () => apiFetch('/api/candidate', { method: 'DELETE' }),
  draftProfile: () => apiFetch('/api/candidate/profile/draft', { method: 'POST' }),
  aliasSuggestions: () => apiFetch('/api/candidate/skills/alias-suggestions'),
};

export const aiApi = {
  status: () => apiFetch('/api/ai/status'),
  setConsent: (granted) => apiFetch('/api/ai/consent', { method: 'PUT', body: { granted } }),
};

export const cvVersionsApi = {
  list: (adId) => apiFetch(adId ? `/api/cv-versions?adId=${encodeURIComponent(adId)}` : '/api/cv-versions'),
  get: (id) => apiFetch(`/api/cv-versions/${id}`),
  generate: (data) => apiFetch('/api/cv-versions/generate', { method: 'POST', body: data }),
  create: (data) => apiFetch('/api/cv-versions', { method: 'POST', body: data }),
  update: (id, data) => apiFetch(`/api/cv-versions/${id}`, { method: 'PUT', body: data }),
  remove: (id) => apiFetch(`/api/cv-versions/${id}`, { method: 'DELETE' }),
  // il file si scarica con un normale collegamento: il browser invia da solo il cookie di sessione
  exportUrl: (id, format) => `${API_BASE}/api/cv-versions/${id}/export?format=${encodeURIComponent(format)}`,
};

export const lettersApi = {
  list: (adId) => apiFetch(adId ? `/api/letters?adId=${encodeURIComponent(adId)}` : '/api/letters'),
  get: (id) => apiFetch(`/api/letters/${id}`),
  generate: (data) => apiFetch('/api/letters', { method: 'POST', body: data }),
  update: (id, content) => apiFetch(`/api/letters/${id}`, { method: 'PUT', body: { content } }),
  remove: (id) => apiFetch(`/api/letters/${id}`, { method: 'DELETE' }),
};

export const evaluationsApi = {
  list: (adId) => apiFetch(adId ? `/api/evaluations?adId=${encodeURIComponent(adId)}` : '/api/evaluations'),
  get: (id) => apiFetch(`/api/evaluations/${id}`),
  create: (adId) => apiFetch('/api/evaluations', { method: 'POST', body: { adId } }),
  remove: (id) => apiFetch(`/api/evaluations/${id}`, { method: 'DELETE' }),
  readability: () => apiFetch('/api/evaluations/readability'),
};

export const adminUsersApi = {
  list: () => apiFetch('/api/admin/users'),
  create: (data) => apiFetch('/api/admin/users', { method: 'POST', body: data }),
  update: (id, data) => apiFetch(`/api/admin/users/${id}`, { method: 'PUT', body: data }),
  resetPassword: (id, sendEmail) => apiFetch(`/api/admin/users/${id}/reset-password`, { method: 'POST', body: { sendEmail } }),
};

export const adminRunsApi = {
  overview: ({ status = '', username = '', limit = 50 } = {}) =>
    apiFetch(`/api/admin/runs?${new URLSearchParams({ status, username, limit })}`),
};

export const geoApi = {
  countries: () => apiFetch('/api/geo/countries'),
  regions: (countryCode) => apiFetch(`/api/geo/countries/${countryCode}/regions`),
  provinces: (regionId) => apiFetch(`/api/geo/regions/${regionId}/provinces`),
};

export const sourcesApi = {
  list: () => apiFetch('/api/sources'),
};

export const robotsApi = {
  list: () => apiFetch('/api/robots'),
  get: (id) => apiFetch(`/api/robots/${id}`),
  create: (data) => apiFetch('/api/robots', { method: 'POST', body: data }),
  update: (id, data) => apiFetch(`/api/robots/${id}`, { method: 'PUT', body: data }),
  setActive: (id, active) => apiFetch(`/api/robots/${id}/status`, { method: 'PATCH', body: { active } }),
  duplicate: (id) => apiFetch(`/api/robots/${id}/duplicate`, { method: 'POST' }),
  remove: (id) => apiFetch(`/api/robots/${id}`, { method: 'DELETE' }),
  run: (id) => apiFetch(`/api/robots/${id}/runs`, { method: 'POST' }),
  runs: (id) => apiFetch(`/api/robots/${id}/runs`),
  runDetail: (id, runId) => apiFetch(`/api/robots/${id}/runs/${runId}`),
  ads: (id, limit = 50) => apiFetch(`/api/robots/${id}/ads?limit=${limit}`),
};

export const adminApi = {
  settings: () => apiFetch('/api/admin/settings'),
  updateSource: (code, data) => apiFetch(`/api/admin/settings/sources/${code}`, { method: 'PUT', body: data }),
  testSource: (code) => apiFetch(`/api/admin/settings/sources/${code}/test`, { method: 'POST' }),
  updateGeneral: (data) => apiFetch('/api/admin/settings/general', { method: 'PUT', body: data }),
  cleanup: () => apiFetch('/api/admin/settings/cleanup', { method: 'POST' }),
  smtp: () => apiFetch('/api/admin/settings/smtp'),
  updateSmtp: (data) => apiFetch('/api/admin/settings/smtp', { method: 'PUT', body: data }),
  testSmtp: (to) => apiFetch('/api/admin/settings/smtp/test', { method: 'POST', body: { to: to || null } }),
};

export const notificationsApi = {
  list: (limit = 20) => apiFetch(`/api/notifications?limit=${limit}`),
  unreadCount: () => apiFetch('/api/notifications/unread-count'),
  read: (id) => apiFetch(`/api/notifications/${id}/read`, { method: 'POST' }),
  readAll: () => apiFetch('/api/notifications/read-all', { method: 'POST' }),
  settings: () => apiFetch('/api/notifications/settings'),
  updateSettings: (data) => apiFetch('/api/notifications/settings', { method: 'PUT', body: data }),
  sendDigest: () => apiFetch('/api/notifications/digest/send', { method: 'POST' }),
};

export const dashboardApi = {
  get: () => apiFetch('/api/dashboard'),
};

export const adsApi = {
  search: (params) => {
    const qs = new URLSearchParams(Object.entries(params).filter(([, v]) => v !== undefined && v !== null && v !== ''));
    return apiFetch(`/api/ads?${qs}`);
  },
  get: (id) => apiFetch(`/api/ads/${id}`),
  counts: () => apiFetch('/api/ads/counts'),
  /** patch: { seen, saved, dismissed, note, applicationStatus } (i campi assenti restano invariati) */
  updateState: (id, patch) => apiFetch(`/api/ads/${id}/state`, { method: 'PATCH', body: patch }),
  markSeen: (robotId) => apiFetch(`/api/ads/mark-seen${robotId ? `?robotId=${robotId}` : ''}`, { method: 'POST' }),
  /** Punteggio personale dell'annuncio con il contributo di ogni criterio. */
  score: (id) => apiFetch(`/api/ads/${id}/score`),
};

export const rankingApi = {
  settings: () => apiFetch('/api/ranking/settings'),
  /** data: { weights: { SKILLS: 0-5, ... }, wantedContracts: ['PERMANENT', ...], minSalaryYear } */
  save: (data) => apiFetch('/api/ranking/settings', { method: 'PUT', body: data }),
};

/** Affinità semantica (Fase 7, facoltativa): il calcolo parte solo da refresh(), mai da una lettura. */
export const semanticApi = {
  status: () => apiFetch('/api/ranking/semantic/status'),
  consent: (granted) => apiFetch('/api/ranking/semantic/consent', { method: 'PUT', body: { granted } }),
  refresh: () => apiFetch('/api/ranking/semantic/refresh', { method: 'POST' }),
  check: () => apiFetch('/api/ranking/semantic/check'),
};

export const interviewApi = {
  topics: (lang) => apiFetch(`/api/interview/topics?lang=${lang}`),
  questions: (lang, kind) => apiFetch(`/api/interview/questions?lang=${lang}${kind ? `&kind=${kind}` : ''}`),
  progress: () => apiFetch('/api/interview/progress'),
  /** status: KNOWN | REVIEW | NONE (toglie il segno) */
  mark: (questionId, status) => apiFetch(`/api/interview/progress/${encodeURIComponent(questionId)}`, { method: 'PUT', body: { status } }),
  reset: (topic) => apiFetch(`/api/interview/progress${topic ? `?topic=${encodeURIComponent(topic)}` : ''}`, { method: 'DELETE' }),
  prepare: (adId) => apiFetch(`/api/interview/prepare?adId=${adId}`),
  /** Valutazione IA della risposta scritta: richiede IA attiva e consenso */
  review: (questionId, lang, answer) => apiFetch('/api/interview/review', { method: 'POST', body: { questionId, lang, answer } }),
  /** Simulazione di colloquio (Fase 14): scelta delle domande, una sola valutazione IA per tutte, storico dei punteggi */
  simulationStart: (options) => apiFetch('/api/interview/simulation/start', { method: 'POST', body: options }),
  simulationEvaluate: (lang, answers) => apiFetch('/api/interview/simulation/evaluate', { method: 'POST', body: { lang, answers } }),
  simulations: () => apiFetch('/api/interview/simulation'),
  simulation: (id) => apiFetch(`/api/interview/simulation/${id}`),
  deleteSimulation: (id) => apiFetch(`/api/interview/simulation/${id}`, { method: 'DELETE' }),
};
