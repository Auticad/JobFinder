import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { adsApi, robotsApi, sourcesApi } from '../api/client.js';
import AdCard from '../components/AdCard.jsx';
import { notRankedLine } from '../rankUtils.js';

const PAGE_SIZE = 20;
const FILTER_KEYS = ['q', 'robotId', 'source', 'days', 'remote', 'location', 'sort'];

/** Schede per stato personale dell'annuncio: chiave per l'API, etichetta e campo dei conteggi. */
const STATE_TABS = [
  { key: 'active', label: 'Tutti', count: 'active' },
  { key: 'new', label: 'Nuovi', count: 'fresh' },
  { key: 'saved', label: 'Salvati', count: 'saved' },
  { key: 'applied', label: 'Candidature', count: 'applied' },
  { key: 'dismissed', label: 'Scartati', count: 'dismissed' },
];

/** true se, dopo la modifica, l'annuncio deve ancora stare nella scheda aperta. */
function belongsTo(state, ad) {
  switch (state) {
    case 'saved':
      return ad.saved;
    case 'applied':
      return !!ad.applicationStatus;
    case 'dismissed':
      return ad.dismissed;
    default:
      return !ad.dismissed;
  }
}

export default function AdsPage() {
  const [params, setParams] = useSearchParams();
  const [robots, setRobots] = useState(null);
  const [sources, setSources] = useState([]);
  const [result, setResult] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [counts, setCounts] = useState(null);
  const [reload, setReload] = useState(0);

  // I filtri vivono nell'URL: si possono condividere e il "indietro" del browser li ripristina
  const filters = useMemo(() => Object.fromEntries(FILTER_KEYS.map((k) => [k, params.get(k) ?? ''])), [params]);
  const page = Number(params.get('page') ?? 0);
  // compatibilità con i vecchi link "?onlyNew=true"
  const state = params.get('state') ?? (params.get('onlyNew') === 'true' ? 'new' : 'active');

  // Campi di testo: aggiornano l'URL con un piccolo ritardo mentre si scrive
  const [text, setText] = useState({ q: filters.q, location: filters.location });
  const debounce = useRef();

  useEffect(() => {
    setText({ q: filters.q, location: filters.location });
  }, [filters.q, filters.location]);

  useEffect(() => {
    Promise.all([robotsApi.list(), sourcesApi.list()])
      .then(([r, s]) => {
        setRobots(r);
        setSources(s);
      })
      .catch((e) => setError(e.message));
  }, []);

  const refreshCounts = () => adsApi.counts().then(setCounts).catch(() => {});
  useEffect(() => {
    refreshCounts();
  }, [reload]);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    adsApi
      .search({
        q: filters.q,
        robotId: filters.robotId,
        source: filters.source,
        days: filters.days,
        remote: filters.remote,
        location: filters.location,
        state: state === 'active' ? undefined : state,
        sort: filters.sort || (filters.q ? 'relevance' : 'date'),
        page,
        size: PAGE_SIZE,
      })
      .then((r) => !cancelled && (setResult(r), setError('')))
      .catch((e) => !cancelled && setError(e.message))
      .finally(() => !cancelled && setLoading(false));
    return () => {
      cancelled = true;
    };
  }, [filters, page, state, reload]);

  function update(changes, { keepPage = false } = {}) {
    const next = new URLSearchParams(params);
    Object.entries(changes).forEach(([k, v]) => (v === '' || v === false || v == null ? next.delete(k) : next.set(k, v)));
    if (!keepPage) next.delete('page');
    setParams(next);
  }

  function onText(field, value) {
    setText((t) => ({ ...t, [field]: value }));
    clearTimeout(debounce.current);
    debounce.current = setTimeout(() => update({ [field]: value.trim() ? value : "" }), 400);
  }

  const goTo = (p) => {
    update({ page: p > 0 ? p : '' }, { keepPage: true });
    window.scrollTo({ top: 0 });
  };

  const hasFilters = FILTER_KEYS.some((k) => filters[k]);

  const resetFilters = () => setParams(state === 'active' ? new URLSearchParams() : new URLSearchParams({ state }));

  /** Salva, scarta, ripristina, segna visto: aggiorna la scheda o la toglie se non appartiene più alla vista. */
  async function changeState(ad, patch) {
    try {
      const updated = await adsApi.updateState(ad.id, patch);
      setResult((r) => {
        if (!r) return r;
        const keep = belongsTo(state, updated);
        return {
          ...r,
          items: keep ? r.items.map((a) => (a.id === ad.id ? updated : a)) : r.items.filter((a) => a.id !== ad.id),
          totalItems: keep ? r.totalItems : r.totalItems - 1,
        };
      });
      refreshCounts();
    } catch (e) {
      setError(e.message);
    }
  }

  async function markAllSeen() {
    try {
      await adsApi.markSeen(filters.robotId || undefined);
      setReload((n) => n + 1);
    } catch (e) {
      setError(e.message);
    }
  }
  const sortValue = filters.sort || (filters.q ? 'relevance' : 'date');

  if (robots && robots.length === 0) {
    return (
      <>
        <PageTitle />
        <div className="empty-state">
          <div className="empty-icon" aria-hidden>🤖</div>
          <h2>Crea il tuo primo robot</h2>
          <p className="muted">Gli annunci arrivano dai tuoi robot: creane uno per ogni posizione che cerchi.</p>
          <Link className="button primary" to="/robots/new">
            Crea un robot
          </Link>
        </div>
      </>
    );
  }

  return (
    <>
      <PageTitle />

      <div className="search-panel">
        <input
          className="search-input"
          type="search"
          placeholder="Cerca per titolo, azienda, località o parole nella descrizione…"
          value={text.q}
          onChange={(e) => onText('q', e.target.value)}
          aria-label="Cerca negli annunci"
        />
        <div className="filters">
          <select value={filters.robotId} onChange={(e) => update({ robotId: e.target.value })} aria-label="Robot">
            <option value="">Tutti i robot</option>
            {robots?.map((r) => (
              <option key={r.id} value={r.id}>
                {r.name}
              </option>
            ))}
          </select>
          <select value={filters.source} onChange={(e) => update({ source: e.target.value })} aria-label="Fonte">
            <option value="">Tutte le fonti</option>
            {sources.map((s) => (
              <option key={s.code} value={s.code}>
                {s.name}
              </option>
            ))}
          </select>
          <select value={filters.days} onChange={(e) => update({ days: e.target.value })} aria-label="Data di pubblicazione">
            <option value="">Qualsiasi data</option>
            <option value="1">Ultime 24 ore</option>
            <option value="3">Ultimi 3 giorni</option>
            <option value="7">Ultima settimana</option>
            <option value="30">Ultimo mese</option>
          </select>
          <select value={filters.remote} onChange={(e) => update({ remote: e.target.value })} aria-label="Remoto">
            <option value="">In sede e da remoto</option>
            <option value="true">Solo da remoto</option>
            <option value="false">Solo in sede</option>
          </select>
          <input
            type="text"
            placeholder="Località (es. Milano)"
            value={text.location}
            onChange={(e) => onText('location', e.target.value)}
            aria-label="Località"
          />
        </div>
      </div>

      <nav className="tabs state-tabs" aria-label="Stato degli annunci">
        {STATE_TABS.map((t) => (
          <button
            key={t.key}
            className={state === t.key ? 'active' : ''}
            aria-current={state === t.key ? 'page' : undefined}
            onClick={() =>
              update({
                state: t.key === 'active' ? '' : t.key,
                onlyNew: '',
                sort: filters.sort === 'status' && t.key !== 'applied' ? '' : filters.sort,
              })
            }
          >
            {t.label}
            {counts && <span className="tab-count">{counts[t.count]}</span>}
          </button>
        ))}
        {counts?.fresh > 0 && (
          <button className="link-button mark-seen" onClick={markAllSeen}>
            Segna tutti come visti{filters.robotId ? ' (questo robot)' : ''}
          </button>
        )}
      </nav>

      {error && <div className="alert">{error}</div>}

      <div className="results-bar">
        <span>
          {result ? (
            <>
              <strong>{result.totalItems}</strong> {result.totalItems === 1 ? 'annuncio' : 'annunci'}
              {loading && <span className="muted"> · aggiornamento…</span>}
            </>
          ) : (
            'Caricamento…'
          )}
          {hasFilters && (
            <button className="link-button" onClick={resetFilters}>
              Azzera filtri
            </button>
          )}
        </span>
        <label className="sort small">
          Ordina per
          <select value={sortValue} onChange={(e) => update({ sort: e.target.value })}>
            <option value="date">Più recenti</option>
            <option value="relevance" disabled={!filters.q}>
              Pertinenza
            </option>
            <option value="found">Ultimi trovati</option>
            <option value="score">Punteggio personale</option>
            {state === 'applied' && <option value="status">Stato candidatura</option>}
          </select>
        </label>
      </div>

      {sortValue === 'score' && result && (
        <div className="notice small" role="status">
          Ordinati per il tuo punteggio personale (0-100). Cambia criteri e pesi in <Link to="/ranking">Classifica</Link>.
          {notRankedLine(result) && <> {notRankedLine(result)}</>}
        </div>
      )}

      {result && result.items.length === 0 && !loading && (
        <div className="empty-state">
          <div className="empty-icon" aria-hidden>🔍</div>
          <h2>{hasFilters ? 'Nessun annuncio con questi filtri' : EMPTY[state].title}</h2>
          <p className="muted">
            {hasFilters ? 'Prova a togliere qualche filtro o a cercare parole diverse.' : EMPTY[state].text}
          </p>
          {hasFilters ? (
            <button className="secondary" onClick={resetFilters}>
              Azzera filtri
            </button>
          ) : state === 'active' && (
            <Link className="button primary" to="/robots">
              Vai ai miei robot
            </Link>
          )}
        </div>
      )}

      {result && result.items.length > 0 && (
        <>
          <ul className={`ad-list ${loading ? 'loading' : ''}`}>
            {result.items.map((ad) => (
              <AdCard key={ad.id} ad={ad} showRobots linkState={{ from: `/?${params}` }} onState={changeState} score={result.scores?.[ad.id]} />
            ))}
          </ul>
          {result.totalPages > 1 && (
            <nav className="pagination" aria-label="Pagine">
              <button className="secondary" disabled={page === 0} onClick={() => goTo(page - 1)}>
                ← Precedente
              </button>
              <span>
                Pagina {page + 1} di {result.totalPages}
              </span>
              <button className="secondary" disabled={page + 1 >= result.totalPages} onClick={() => goTo(page + 1)}>
                Successiva →
              </button>
            </nav>
          )}
        </>
      )}
    </>
  );
}

const EMPTY = {
  active: { title: 'Nessun annuncio ancora', text: 'Esegui i tuoi robot per raccogliere i primi annunci.' },
  new: { title: 'Nessun annuncio nuovo', text: 'Hai già visto tutti gli annunci trovati dai tuoi robot.' },
  saved: { title: 'Nessun annuncio salvato', text: 'Usa "☆ Salva" sugli annunci che vuoi ritrovare.' },
  applied: { title: 'Nessuna candidatura', text: "Dal dettaglio di un annuncio puoi segnare di esserti candidato." },
  dismissed: { title: 'Nessun annuncio scartato', text: 'Gli annunci scartati non ricompaiono nelle ricerche: li ritrovi qui.' },
};

function PageTitle() {
  return (
    <header className="page-header">
      <div>
        <h1>Annunci</h1>
        <p className="muted">Tutti gli annunci trovati dai tuoi robot.</p>
      </div>
    </header>
  );
}
