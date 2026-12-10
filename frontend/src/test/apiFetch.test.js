import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, apiFetch, readCookie } from '../api/client.js';

function response(status, body) {
  return Promise.resolve({
    status,
    ok: status >= 200 && status < 300,
    json: () => Promise.resolve(body),
  });
}

function setCookie(name, value) {
  document.cookie = `${name}=${value}; path=/`;
}

function clearCookie(name) {
  document.cookie = `${name}=; path=/; expires=Thu, 01 Jan 1970 00:00:00 GMT`;
}

describe('apiFetch (sessione su cookie)', () => {
  const assign = vi.fn();

  beforeEach(() => {
    assign.mockReset();
    vi.stubGlobal('location', { assign, pathname: '/' });
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    clearCookie('XSRF-TOKEN');
  });

  it('invia i cookie senza intestazione Authorization e restituisce i dati', async () => {
    const fetchMock = vi.fn(() => response(200, { ok: true }));
    vi.stubGlobal('fetch', fetchMock);
    await expect(apiFetch('/api/robots')).resolves.toEqual({ ok: true });
    const options = fetchMock.mock.calls[0][1];
    expect(options.credentials).toBe('same-origin');
    expect(options.headers.Authorization).toBeUndefined();
  });

  it('ripete il valore anti-CSRF solo nelle richieste che modificano dati', async () => {
    setCookie('XSRF-TOKEN', 'valore-csrf');
    const fetchMock = vi.fn(() => response(200, {}));
    vi.stubGlobal('fetch', fetchMock);
    await apiFetch('/api/robots');
    await apiFetch('/api/robots', { method: 'POST', body: { a: 1 } });
    expect(fetchMock.mock.calls[0][1].headers['X-XSRF-TOKEN']).toBeUndefined();
    expect(fetchMock.mock.calls[1][1].headers['X-XSRF-TOKEN']).toBe('valore-csrf');
  });

  it('legge un cookie per nome senza confonderlo con altri', () => {
    setCookie('XSRF-TOKEN', 'abc=123');
    expect(readCookie('XSRF-TOKEN')).toBe('abc=123');
    expect(readCookie('altro')).toBeNull();
  });

  it('mostra il messaggio del server in caso di errore', async () => {
    vi.stubGlobal('fetch', vi.fn(() => response(400, { message: 'Email non valida' })));
    await expect(apiFetch('/api/profile', { method: 'PUT', body: {} }))
      .rejects.toEqual(new ApiError('Email non valida', 400));
  });

  it('con la sessione scaduta la rinnova e ripete la richiesta', async () => {
    const calls = [];
    const fetchMock = vi.fn((url) => {
      calls.push(url);
      if (url === '/api/auth/refresh') return response(200, {});
      return calls.filter((u) => u === '/api/robots').length === 1
        ? response(401, { message: 'Non autenticato' })
        : response(200, { robots: [] });
    });
    vi.stubGlobal('fetch', fetchMock);
    await expect(apiFetch('/api/robots')).resolves.toEqual({ robots: [] });
    expect(calls).toEqual(['/api/robots', '/api/auth/refresh', '/api/robots']);
    expect(assign).not.toHaveBeenCalled();
  });

  it('se il rinnovo fallisce torna al login', async () => {
    vi.stubGlobal('fetch', vi.fn((url) =>
      url === '/api/auth/refresh' ? response(401, { message: 'Sessione scaduta' }) : response(401, {})));
    await expect(apiFetch('/api/robots')).rejects.toMatchObject({ status: 401 });
    expect(assign).toHaveBeenCalledWith('/login');
  });

  it('il controllo iniziale della sessione non porta al login', async () => {
    vi.stubGlobal('fetch', vi.fn(() => response(401, {})));
    await expect(apiFetch('/api/auth/me', { redirectOnExpired: false })).rejects.toMatchObject({ status: 401 });
    expect(assign).not.toHaveBeenCalled();
  });

  it('più richieste scadute insieme condividono un solo rinnovo', async () => {
    let refreshes = 0;
    const seen = {};
    vi.stubGlobal('fetch', vi.fn((url) => {
      if (url === '/api/auth/refresh') {
        refreshes += 1;
        return response(200, {});
      }
      seen[url] = (seen[url] ?? 0) + 1;
      return seen[url] === 1 ? response(401, {}) : response(200, { url });
    }));
    const results = await Promise.all([apiFetch('/api/a'), apiFetch('/api/b')]);
    expect(results).toEqual([{ url: '/api/a' }, { url: '/api/b' }]);
    expect(refreshes).toBe(1);
  });

  it('un 401 del login (credenziali errate) non tenta il rinnovo', async () => {
    const fetchMock = vi.fn(() => response(401, { message: 'Credenziali non valide' }));
    vi.stubGlobal('fetch', fetchMock);
    await expect(apiFetch('/api/auth/login', { method: 'POST', body: {}, auth: false }))
      .rejects.toEqual(new ApiError('Credenziali non valide', 401));
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(assign).not.toHaveBeenCalled();
  });

  it('con la password temporanea porta alla pagina del cambio', async () => {
    vi.stubGlobal('fetch', vi.fn(() => response(403, { code: 'PASSWORD_CHANGE_REQUIRED', message: 'Cambia' })));
    await expect(apiFetch('/api/robots')).rejects.toBeInstanceOf(ApiError);
    expect(assign).toHaveBeenCalledWith('/change-password');
  });

  it('segnala il server non raggiungibile', async () => {
    vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new TypeError('network'))));
    await expect(apiFetch('/api/robots')).rejects.toMatchObject({ status: 0 });
  });

  it('con un FormData non imposta il tipo JSON e non lo converte in testo', async () => {
    setCookie('XSRF-TOKEN', 'valore-csrf');
    const fetchMock = vi.fn(() => response(201, { ok: true }));
    vi.stubGlobal('fetch', fetchMock);
    const form = new FormData();
    form.append('file', new Blob(['%PDF-1.7 prova'], { type: 'application/pdf' }), 'cv.pdf');
    await apiFetch('/api/candidate/cv', { method: 'POST', body: form });
    const options = fetchMock.mock.calls[0][1];
    expect(options.body).toBe(form);
    expect(options.headers['Content-Type']).toBeUndefined();
    expect(options.headers['X-XSRF-TOKEN']).toBe('valore-csrf');
  });
});
