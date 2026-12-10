import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { adsApi } from '../api/client.js';
import { APPLICATION_STATUS, formatDate } from '../labels.js';

const COLUMNS = Object.keys(APPLICATION_STATUS);

/** Candidature dell'utente in colonne per stato: Candidato, Colloquio, Offerta, Rifiutato. */
export default function ApplicationsPage() {
  const [ads, setAds] = useState(null);
  const [total, setTotal] = useState(0);
  const [error, setError] = useState('');

  useEffect(() => {
    adsApi
      .search({ state: 'applied', sort: 'status', size: 100 })
      .then((r) => {
        setAds(r.items);
        setTotal(r.totalItems);
      })
      .catch((e) => setError(e.message));
  }, []);

  async function move(ad, applicationStatus) {
    try {
      const updated = await adsApi.updateState(ad.id, { applicationStatus });
      setAds((list) =>
        updated.applicationStatus ? list.map((a) => (a.id === ad.id ? updated : a)) : list.filter((a) => a.id !== ad.id),
      );
      if (!updated.applicationStatus) setTotal((t) => t - 1);
    } catch (e) {
      setError(e.message);
    }
  }

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Candidature</h1>
          <p className="muted">
            Le offerte a cui ti sei candidato, divise per stato. Per aggiungerne una usa "✓ Mi sono candidato" sulla scheda dell'annuncio, oppure il menu "Candidatura" nel suo dettaglio.
          </p>
        </div>
      </header>

      {error && <div className="alert">{error}</div>}
      {!ads && !error && <p className="muted">Caricamento…</p>}

      {ads && ads.length === 0 && (
        <div className="empty-state">
          <div className="empty-icon" aria-hidden>📋</div>
          <h2>Nessuna candidatura</h2>
          <p className="muted">Quando ti candidi a un'offerta, premi "✓ Mi sono candidato" sulla sua scheda in Annunci: comparirà qui.</p>
          <Link className="button primary" to="/">
            Vai agli annunci
          </Link>
        </div>
      )}

      {ads && ads.length > 0 && (
        <>
          {total > ads.length && (
            <p className="small muted">Sono mostrate le {ads.length} candidature aggiornate più di recente su {total}.</p>
          )}
          <div className="kanban">
            {COLUMNS.map((col) => {
              const items = ads.filter((a) => a.applicationStatus === col);
              return (
                <section key={col} className={`kanban-col status-${col.toLowerCase()}`} aria-label={APPLICATION_STATUS[col]}>
                  <h2>
                    {APPLICATION_STATUS[col]} <span className="tab-count">{items.length}</span>
                  </h2>
                  {items.length === 0 && <p className="small muted kanban-empty">Nessuna</p>}
                  {items.map((ad) => (
                    <article key={ad.id} className="kanban-card">
                      <Link to={`/ads/${ad.id}`} state={{ from: '/applications' }} className="kanban-title">
                        {ad.title}
                      </Link>
                      <div className="small muted">{[ad.company, ad.location].filter(Boolean).join(' · ')}</div>
                      {ad.note && (
                        <p className="kanban-note small" title={ad.note}>
                          📝 {ad.note}
                        </p>
                      )}
                      <div className="kanban-foot">
                        <span className="small muted">
                          {ad.appliedAt ? `Dal ${formatDate(ad.appliedAt)}` : ''}
                        </span>
                        <select
                          className="small"
                          value={ad.applicationStatus}
                          onChange={(e) => move(ad, e.target.value)}
                          aria-label={`Stato della candidatura per ${ad.title}`}
                        >
                          {COLUMNS.map((c) => (
                            <option key={c} value={c}>
                              {APPLICATION_STATUS[c]}
                            </option>
                          ))}
                          <option value="">Togli candidatura</option>
                        </select>
                      </div>
                    </article>
                  ))}
                </section>
              );
            })}
          </div>
        </>
      )}
    </>
  );
}
