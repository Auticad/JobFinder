import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { adsApi, candidateApi, evaluationsApi } from '../api/client.js';
import AiNotice, { useAiStatus } from '../components/AiNotice.jsx';
import ReadabilityChecks from '../components/ReadabilityChecks.jsx';
import { aiBlockedReason, aiReady } from '../aiUtils.js';
import {
  REQUIREMENT_STATUS, REQUIREMENT_TYPE, SUGGESTION_KIND, listLine, mustLine, niceLine, readabilityLine,
} from '../evalUtils.js';
import { formatDateTime } from '../labels.js';

export default function EvaluationsPage() {
  const [params, setParams] = useSearchParams();
  const adParam = params.get('ad');
  const { status, error: statusError, refresh, setStatus } = useAiStatus();
  const [items, setItems] = useState(null);
  const [selectedId, setSelectedId] = useState(null);
  const [error, setError] = useState(null);

  const reload = useCallback(async () => {
    try {
      setItems(await evaluationsApi.list());
    } catch (e) {
      setError(e.message);
    }
  }, []);

  useEffect(() => {
    reload();
  }, [reload]);

  // dalla pagina di un annuncio si arriva con ?ad=ID: si apre il modulo di valutazione
  const adId = adParam && /^\d+$/.test(adParam) ? Number(adParam) : null;

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Valutazioni del CV</h1>
          <p className="muted">
            Il tuo CV confrontato con un annuncio: quali requisiti compaiono, quali mancano e quanto il file è leggibile. Non è un punteggio ATS:
            nessuno conosce l'algoritmo dei singoli ATS, quindi qui si misurano solo cose che puoi verificare sul testo.
          </p>
        </div>
      </header>
      {error && <div className="alert" role="alert">{error}</div>}
      <AiNotice status={status} error={statusError} onChange={setStatus} />

      {adId && (
        <Evaluator
          adId={adId}
          status={status}
          onDone={async (ev) => {
            await Promise.all([reload(), refresh()]);
            setSelectedId(ev.id);
            setParams({}, { replace: true });
          }}
          onCancel={() => setParams({}, { replace: true })}
        />
      )}

      <div className="letters-grid">
        <section className="card letters-list" aria-labelledby="eval-list-title">
          <h2 id="eval-list-title">Le tue valutazioni</h2>
          {!items && <p className="muted">Caricamento…</p>}
          {items && items.length === 0 && (
            <p className="muted small">
              Non hai ancora valutazioni. Apri un annuncio e premi «Valuta il CV»: <Link to="/">vai agli annunci</Link>.
            </p>
          )}
          <ul className="letter-items">
            {(items ?? []).map((ev) => (
              <li key={ev.id}>
                <button className={`letter-item ${ev.id === selectedId ? 'selected' : ''}`} onClick={() => setSelectedId(ev.id)}>
                  <strong>{ev.adTitle || 'Annuncio'}</strong>
                  <span className="muted small">{[ev.adCompany, formatDateTime(ev.createdAt)].filter(Boolean).join(' · ')}</span>
                  <span className="muted small">{listLine(ev)}</span>
                </button>
              </li>
            ))}
          </ul>
        </section>

        <section className="card letters-editor" aria-live="polite">
          {selectedId ? (
            <Detail
              key={selectedId}
              id={selectedId}
              status={status}
              onDeleted={async () => {
                setSelectedId(null);
                await reload();
              }}
              onRedo={(id) => setParams({ ad: String(id) })}
            />
          ) : (
            <p className="muted">Scegli una valutazione dall'elenco per vedere i requisiti, le prove e i suggerimenti.</p>
          )}
        </section>
      </div>
    </>
  );
}

function Evaluator({ adId, status, onDone, onCancel }) {
  const [ad, setAd] = useState(null);
  const [hasCv, setHasCv] = useState(null);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);

  useEffect(() => {
    setAd(null);
    adsApi.get(adId).then(setAd).catch((e) => setMsg({ error: true, text: e.message }));
    candidateApi.cvs().then((l) => setHasCv(l.some((c) => c.current))).catch(() => setHasCv(null));
  }, [adId]);

  const blocked = aiBlockedReason(status);

  async function submit(e) {
    e.preventDefault();
    if (busy || !aiReady(status)) return;
    setBusy(true);
    setMsg(null);
    try {
      await onDone(await evaluationsApi.create(adId));
    } catch (err) {
      setMsg({ error: true, text: err.message });
      setBusy(false);
    }
  }

  return (
    <form className="card stack-form generator" onSubmit={submit} aria-labelledby="ev-title">
      <h2 id="ev-title">Nuova valutazione</h2>
      {ad ? (
        <p>
          Annuncio <strong>{ad.title}</strong>
          {ad.company ? ` di ${ad.company}` : ''}. <Link to={`/ads/${ad.id}`}>Apri l'annuncio</Link>
        </p>
      ) : (
        <p className="muted">Caricamento dell'annuncio…</p>
      )}
      <p className="small muted">
        All'IA viene inviato solo il testo dell'annuncio, per elencarne i requisiti: il tuo CV e il tuo profilo restano nel portale e il confronto lo fa il
        programma. Si legge la descrizione completa dell'annuncio se il portale l'ha raccolta (fino a 8.000 caratteri); altrimenti solo l'estratto, e i requisiti
        scritti oltre non si possono valutare.
      </p>
      {hasCv === false && (
        <div className="alert" role="alert">Non hai un CV corrente: <Link to="/candidate">caricalo prima</Link>.</div>
      )}
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}
      <div className="actions">
        <button type="submit" className="primary small" disabled={busy || !ad || hasCv === false || !aiReady(status)}>
          {busy ? 'Valutazione in corso…' : 'Valuta il mio CV'}
        </button>
        <button type="button" className="secondary small" onClick={onCancel} disabled={busy}>Annulla</button>
        {blocked && !busy && <span className="small muted">{blocked}</span>}
      </div>
      <p className="small muted">Ogni valutazione conta come una richiesta della quota giornaliera. Se rivaluti lo stesso annuncio senza aver cambiato il CV (per esempio dopo aver modificato il profilo) si riusa la risposta già in cache e non si paga una nuova chiamata.</p>
    </form>
  );
}

function Detail({ id, status, onDeleted, onRedo }) {
  const [ev, setEv] = useState(null);
  const [msg, setMsg] = useState(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    evaluationsApi.get(id).then(setEv).catch((e) => setMsg({ error: true, text: e.message }));
  }, [id]);

  if (!ev) return msg ? <div className="alert" role="alert">{msg.text}</div> : <p className="muted">Caricamento…</p>;
  const r = ev.result;

  async function remove() {
    if (!window.confirm('Eliminare questa valutazione? L\'operazione non si può annullare.')) return;
    setBusy(true);
    try {
      await evaluationsApi.remove(id);
      await onDeleted();
    } catch (e) {
      setMsg({ error: true, text: e.message });
      setBusy(false);
    }
  }

  return (
    <>
      <h2>{ev.adTitle || 'Annuncio'}{ev.adCompany ? ` · ${ev.adCompany}` : ''}</h2>
      <p className="muted small">
        CV valutato: {ev.cvFilename || 'non più disponibile'} · valutazione del {formatDateTime(ev.createdAt)}
        {ev.adId ? <> · <Link to={`/ads/${ev.adId}`}>apri l'annuncio</Link></> : ' · annuncio non più nel portale'}
      </p>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}

      <div className="eval-summary" role="group" aria-label="Riepilogo">
        <p><strong>{mustLine(r.summary)}</strong></p>
        <p>{niceLine(r.summary)}</p>
        <p>{readabilityLine(r.readability)}</p>
      </div>

      <p className="small muted">
        La valutazione si basa su un testo dell'annuncio di {r.adTextChars} caratteri (estratto o descrizione completa, fino a 8.000): i requisiti scritti
        altrove nell'annuncio originale non sono inclusi.
        {r.droppedRequirements > 0 && ` ${r.droppedRequirements} requisiti proposti dall'IA sono stati scartati perché la frase indicata non compare nell'annuncio.`}
      </p>

      <h3>Requisiti dell'annuncio</h3>
      <ul className="req-list">
        {r.requirements.map((q, i) => (
          <li key={i} className={`req req-${q.status.toLowerCase().replace('_', '-')}`}>
            <div className="req-head">
              <strong>{q.label}</strong>
              <span className="tag">{REQUIREMENT_TYPE[q.type] ?? q.type}</span>
              <span className={`tag tag-${q.status.toLowerCase().replace('_', '-')}`}>{REQUIREMENT_STATUS[q.status] ?? q.status}</span>
            </div>
            <div className="small muted">Dall'annuncio: «{q.quote}»</div>
            {q.cvSnippet && <div className="small">Nel CV: «{q.cvSnippet}»</div>}
            {q.profileSnippet && <div className="small">Nel profilo: «{q.profileSnippet}»</div>}
            {q.status === 'MISSING' && <div className="small muted">Cercato: {q.terms.join(', ')}</div>}
          </li>
        ))}
      </ul>

      <h3>Suggerimenti</h3>
      {r.suggestions.length === 0 ? (
        <p className="small muted">Nessun suggerimento: i requisiti individuati compaiono nel CV e i controlli di leggibilità sono a posto.</p>
      ) : (
        <ul className="sug-list">
          {r.suggestions.map((s, i) => (
            <li key={i} className="sug">
              <div className="req-head">
                <strong>{s.title}</strong>
                <span className="tag">{SUGGESTION_KIND[s.kind] ?? s.kind}</span>
              </div>
              <div className="small">{s.text}</div>
              {s.adQuote && <div className="small muted">Nasce da questa frase dell'annuncio: «{s.adQuote}»</div>}
              {s.evidence && <div className="small muted">Osservato: {s.evidence}</div>}
            </li>
          ))}
        </ul>
      )}

      <h3>Leggibilità del file</h3>
      <ReadabilityChecks report={r.readability} />

      <div className="ai-box ai-off">
        <strong>Cosa non dice questa valutazione.</strong>
        <ul className="small">
          <li>Non dice se un ATS reale ti scarterebbe o ti promuoverebbe: gli algoritmi dei singoli ATS non sono pubblici.</li>
          <li>«Nel CV» significa che una delle forme cercate compare come parola intera: non misura il livello né gli anni di esperienza.</li>
          <li>Un requisito scritto con parole diverse da quelle cercate risulta «Non trovato»: controllalo a mano prima di cambiare il CV.</li>
          <li>Colonne, tabelle e caselle di testo non sono giudicate: si controlla il testo, non l'impaginazione.</li>
        </ul>
      </div>

      <div className="actions">
        {ev.adId && (
          <button className="secondary small" onClick={() => onRedo(ev.adId)} disabled={busy || !aiReady(status)}
            title={aiReady(status) ? 'Valuta di nuovo con il CV corrente' : aiBlockedReason(status)}>
            Rivaluta con il CV corrente
          </button>
        )}
        <button className="danger small" onClick={remove} disabled={busy}>Elimina</button>
      </div>
    </>
  );
}
