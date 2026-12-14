import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { adsApi, notificationsApi } from '../api/client.js';
import { formatDate } from '../labels.js';
import {
  applyUpdate,
  BOARD_COLUMNS,
  COLUMN_LABEL,
  columnOf,
  daysInColumn,
  daysLabel,
  daysWithoutNews,
  DEFAULT_STALLED_DAYS,
  groupByColumn,
  interviewIsPast,
  interviewLabel,
  isInterviewColumn,
  isStalled,
  mergeBoard,
  needsInterviewDate,
  patchForColumn,
  patchForRemoval,
  REMOVE,
  stalledLabel,
  TO_APPLY,
  toInputValue,
} from '../applicationsUtils.js';
import { trainingLink } from '../trainingUtils.js';

const PAGE = 100;

/**
 * Bacheca delle candidature, in colonne colorate. «Da candidare» raccoglie gli annunci salvati senza candidatura;
 * le altre colonne sono gli stati della candidatura. Una scheda si sposta trascinandola, oppure dal menu in fondo
 * alla scheda (che serve anche da tastiera); un clic sulla scheda apre l'annuncio. Nessuno spostamento è automatico.
 */
export default function ApplicationsPage() {
  const navigate = useNavigate();
  const [ads, setAds] = useState(null);
  const [partial, setPartial] = useState(false);
  const [error, setError] = useState('');
  const [live, setLive] = useState('');
  const [dragId, setDragId] = useState(null);
  const [over, setOver] = useState(null);
  const [stalledDays, setStalledDays] = useState(DEFAULT_STALLED_DAYS);
  const [editing, setEditing] = useState(null); // annuncio di cui si sta scegliendo la data del colloquio
  const [interviewValue, setInterviewValue] = useState('');

  useEffect(() => {
    notificationsApi.settings().then((s) => setStalledDays(s.stalledDays)).catch(() => {});
    Promise.all([
      adsApi.search({ state: 'applied', sort: 'status', size: PAGE }),
      adsApi.search({ state: 'saved', size: PAGE }),
    ])
      .then(([applied, saved]) => {
        setAds(mergeBoard(applied.items, saved.items));
        setPartial(applied.totalItems > applied.items.length || saved.totalItems > saved.items.length);
      })
      .catch((e) => setError(e.message));
  }, []);

  const groups = useMemo(() => groupByColumn(ads ?? []), [ads]);
  const stalledCount = useMemo(() => (ads ?? []).filter((a) => isStalled(a, stalledDays)).length, [ads, stalledDays]);

  async function move(ad, target) {
    const label = target === REMOVE ? 'tolta dalla bacheca' : `spostata in «${COLUMN_LABEL[target]}»`;
    if (target !== REMOVE && columnOf(ad) === target) return;
    try {
      setError('');
      const patch = target === REMOVE ? patchForRemoval(ad) : patchForColumn(target);
      const updated = await adsApi.updateState(ad.id, patch);
      setAds((list) => applyUpdate(list, updated));
      setLive(`«${ad.title}» ${label}`);
      // una scheda che arriva in un colloquio senza data: si chiede subito la data (si può saltare)
      if (target !== REMOVE && needsInterviewDate(updated)) openInterviewEditor(updated);
    } catch (e) {
      setError(e.message);
    }
  }

  function openInterviewEditor(ad) {
    setEditing(ad.id);
    setInterviewValue(toInputValue(ad.interviewAt));
  }

  async function saveInterview(ad, value) {
    try {
      setError('');
      const updated = await adsApi.updateState(ad.id, { interviewAt: value });
      setAds((list) => applyUpdate(list, updated));
      setEditing(null);
      setLive(value ? `Colloquio di «${ad.title}» fissato` : `Data del colloquio di «${ad.title}» tolta`);
    } catch (e) {
      setError(e.message);
    }
  }

  /** «Ancora in corso» (la scheda non è ferma, il conteggio riparte) e simili: modifiche che non spostano la scheda. */
  async function patchOnly(ad, patch, message) {
    try {
      setError('');
      const updated = await adsApi.updateState(ad.id, patch);
      setAds((list) => applyUpdate(list, updated));
      setLive(message);
    } catch (e) {
      setError(e.message);
    }
  }

  // ---- trascinamento (senza librerie: gli eventi del browser) ----
  function onDragStart(e, ad) {
    e.dataTransfer.setData('text/plain', String(ad.id));
    e.dataTransfer.effectAllowed = 'move';
    setDragId(ad.id);
  }
  function onDragEnd() {
    setDragId(null);
    setOver(null);
  }
  function onDragOver(e, column) {
    if (dragId === null) return;
    e.preventDefault();
    e.dataTransfer.dropEffect = 'move';
    if (over !== column) setOver(column);
  }
  function onDragLeave(e, column) {
    if (!e.currentTarget.contains(e.relatedTarget) && over === column) setOver(null);
  }
  function onDrop(e, column) {
    e.preventDefault();
    const id = dragId ?? Number(e.dataTransfer.getData('text/plain'));
    const ad = ads.find((a) => a.id === id);
    setDragId(null);
    setOver(null);
    if (ad) move(ad, column);
  }

  /** Un clic sulla scheda apre l'annuncio, tranne sui comandi (menu, pulsanti, link) che hanno la loro azione. */
  function openAd(e, ad) {
    if (e.target.closest('select, button, a, input, label')) return;
    navigate(`/ads/${ad.id}`, { state: { from: '/applications' } });
  }

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Candidature</h1>
          <p className="muted">
            Trascina le schede da una colonna all'altra, oppure usa il menu in fondo alla scheda. Un clic sulla scheda apre l'annuncio.
            «Da candidare» raccoglie gli annunci che hai salvato con «☆ Salva»; per candidarti usa «✓ Mi sono candidato» sulla scheda dell'annuncio.
          </p>
        </div>
      </header>

      {error && <div className="alert" role="alert">{error}</div>}
      {stalledCount > 0 && (
        <div className="notice" role="status">
          <strong>{stalledCount === 1 ? '1 candidatura senza novità' : `${stalledCount} candidature senza novità`}</strong> da oltre {stalledDays} giorni
          (le trovi evidenziate). Il portale non sposta nulla da solo: per ciascuna scegli «Ancora in corso» oppure «Nessuna risposta».
        </div>
      )}
      {!ads && !error && <p className="muted">Caricamento…</p>}
      <div className="kanban-live" role="status" aria-live="polite">{live}</div>

      {ads && ads.length === 0 && (
        <div className="empty-state">
          <div className="empty-icon" aria-hidden>📋</div>
          <h2>Nessuna scheda</h2>
          <p className="muted">
            Salva un annuncio con «☆ Salva»: comparirà in «Da candidare». Quando ti candidi, premi «✓ Mi sono candidato» e potrai spostarlo da una colonna all'altra.
          </p>
          <Link className="button primary" to="/">
            Vai agli annunci
          </Link>
        </div>
      )}

      {ads && ads.length > 0 && (
        <>
          {partial && (
            <p className="small muted">Per ogni elenco sono mostrate al massimo {PAGE} schede, le più recenti.</p>
          )}
          <div className="kanban-scroll">
            <div className="kanban">
              {BOARD_COLUMNS.map((column) => {
                const items = groups[column];
                return (
                  <section
                    key={column}
                    className={`kanban-col status-${column.toLowerCase()}${over === column ? ' drop-target' : ''}`}
                    aria-label={COLUMN_LABEL[column]}
                    onDragOver={(e) => onDragOver(e, column)}
                    onDragLeave={(e) => onDragLeave(e, column)}
                    onDrop={(e) => onDrop(e, column)}
                  >
                    <h2>
                      {COLUMN_LABEL[column]} <span className="tab-count">{items.length}</span>
                    </h2>
                    {items.length === 0 && (
                      <p className="small muted kanban-empty">{dragId === null ? 'Nessuna' : 'Rilascia qui'}</p>
                    )}
                    {items.map((ad) => {
                      const days = daysInColumn(ad);
                      const stalled = isStalled(ad, stalledDays);
                      return (
                        <article
                          key={ad.id}
                          className={`kanban-card${dragId === ad.id ? ' dragging' : ''}${column === 'NO_REPLY' ? ' no-reply' : ''}${stalled ? ' stalled' : ''}`}
                          draggable
                          onDragStart={(e) => onDragStart(e, ad)}
                          onDragEnd={onDragEnd}
                          onClick={(e) => openAd(e, ad)}
                        >
                          <Link to={`/ads/${ad.id}`} state={{ from: '/applications' }} className="kanban-title">
                            {ad.title}
                          </Link>
                          <div className="small muted">{[ad.company, ad.location].filter(Boolean).join(' · ')}</div>
                          {days !== null && (
                            <span className="kanban-age" title="Giorni dall'ultimo cambio di stato">
                              {daysLabel(days)}
                            </span>
                          )}
                          {isInterviewColumn(column) && (
                            <div className="kanban-interview small">
                              {editing === ad.id ? (
                                <form
                                  onSubmit={(e) => {
                                    e.preventDefault();
                                    saveInterview(ad, interviewValue);
                                  }}
                                >
                                  <label htmlFor={`iv-${ad.id}`} className="visually-hidden">Data e ora del colloquio</label>
                                  <input
                                    id={`iv-${ad.id}`}
                                    type="datetime-local"
                                    value={interviewValue}
                                    onChange={(e) => setInterviewValue(e.target.value)}
                                    autoFocus
                                  />
                                  <div className="kanban-actions">
                                    <button type="submit" className="primary small" disabled={!interviewValue}>Salva</button>
                                    {ad.interviewAt && (
                                      <button type="button" className="secondary small" onClick={() => saveInterview(ad, '')}>Togli</button>
                                    )}
                                    <button type="button" className="secondary small" onClick={() => setEditing(null)}>Annulla</button>
                                  </div>
                                </form>
                              ) : ad.interviewAt ? (
                                <button
                                  type="button"
                                  className={`link-button${interviewIsPast(ad) ? ' muted' : ''}`}
                                  onClick={() => openInterviewEditor(ad)}
                                  title="Cambia data e ora del colloquio"
                                >
                                  📅 {interviewLabel(ad)}
                                  {interviewIsPast(ad) ? ' (passato)' : ''}
                                </button>
                              ) : (
                                <button type="button" className="link-button" onClick={() => openInterviewEditor(ad)}>
                                  + Data del colloquio
                                </button>
                              )}
                            </div>
                          )}
                          {stalled && (
                            <div className="kanban-stalled small" role="group" aria-label="Candidatura senza novità">
                              <span>⏳ {stalledLabel(daysWithoutNews(ad))}</span>
                              <div className="kanban-actions">
                                <button
                                  type="button"
                                  className="secondary small"
                                  onClick={() => patchOnly(ad, { stillActive: true }, `«${ad.title}» ancora in corso`)}
                                >
                                  Ancora in corso
                                </button>
                                <button type="button" className="secondary small" onClick={() => move(ad, 'NO_REPLY')}>
                                  Nessuna risposta
                                </button>
                              </div>
                            </div>
                          )}
                          {ad.note && (
                            <p className="kanban-note small" title={ad.note}>
                              📝 {ad.note}
                            </p>
                          )}
                          {(column === 'APPLIED' || column === 'NO_REPLY') && (
                            <Link className="small" to={`/letters?ad=${ad.id}&kind=FOLLOW_UP`}>
                              ✉ Scrivi un sollecito
                            </Link>
                          )}
                          {isInterviewColumn(column) && (
                            <Link className="small" to={trainingLink(ad.id)}>
                              🎤 Prepara il colloquio
                            </Link>
                          )}
                          {isInterviewColumn(column) && (
                            <Link className="small" to={`/letters?ad=${ad.id}&kind=THANK_YOU`}>
                              ✉ Scrivi un ringraziamento
                            </Link>
                          )}
                          <div className="kanban-foot">
                            <span className="small muted">
                              {column !== TO_APPLY && ad.appliedAt ? `Candidato il ${formatDate(ad.appliedAt)}` : ''}
                            </span>
                            <select
                              className="small"
                              value={column}
                              onChange={(e) => move(ad, e.target.value)}
                              aria-label={`Sposta «${ad.title}»`}
                            >
                              {BOARD_COLUMNS.map((c) => (
                                <option key={c} value={c}>
                                  {COLUMN_LABEL[c]}
                                </option>
                              ))}
                              <option value={REMOVE}>{column === TO_APPLY ? 'Togli dai salvati' : 'Togli candidatura'}</option>
                            </select>
                          </div>
                        </article>
                      );
                    })}
                  </section>
                );
              })}
            </div>
          </div>
        </>
      )}
    </>
  );
}
