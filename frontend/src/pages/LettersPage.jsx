import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { adsApi, lettersApi } from '../api/client.js';
import AiNotice, { useAiStatus } from '../components/AiNotice.jsx';
import { LETTER_KINDS, LETTER_LANGUAGES, LETTER_TONES, aiBlockedReason, aiReady, letterFileName, wordCount } from '../aiUtils.js';
import { formatDateTime } from '../labels.js';

export default function LettersPage() {
  const [params, setParams] = useSearchParams();
  const adParam = params.get('ad');
  const kindParam = params.get('kind');
  const { status, error: statusError, refresh, setStatus } = useAiStatus();
  const [letters, setLetters] = useState(null);
  const [selectedId, setSelectedId] = useState(null);
  const [error, setError] = useState(null);

  const reload = useCallback(async () => {
    try {
      setLetters(await lettersApi.list());
    } catch (e) {
      setError(e.message);
    }
  }, []);

  useEffect(() => {
    reload();
  }, [reload]);

  // dalla pagina di un annuncio si arriva con ?ad=ID: si apre il modulo di generazione
  const adId = adParam && /^\d+$/.test(adParam) ? Number(adParam) : null;
  const kind = kindParam && kindParam in LETTER_KINDS ? kindParam : 'COVER';

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Lettere e messaggi</h1>
          <p className="muted">
            Lettere di presentazione, solleciti e ringraziamenti dopo il colloquio: bozze scritte dall'IA a partire dall'annuncio, dal tuo CV e dal profilo. Sono un punto di partenza: rileggi e correggi sempre prima di inviare.
          </p>
        </div>
      </header>
      {error && <div className="alert" role="alert">{error}</div>}
      <AiNotice status={status} error={statusError} onChange={setStatus} />

      {adId && (
        <Generator
          adId={adId}
          initialKind={kind}
          status={status}
          onDone={async (letter) => {
            await Promise.all([reload(), refresh()]);
            setSelectedId(letter.id);
            setParams({}, { replace: true });
          }}
          onCancel={() => setParams({}, { replace: true })}
        />
      )}

      <div className="letters-grid">
        <section className="card letters-list" aria-labelledby="letters-list-title">
          <h2 id="letters-list-title">I tuoi testi</h2>
          {!letters && <p className="muted">Caricamento…</p>}
          {letters && letters.length === 0 && (
            <p className="muted small">
              Non hai ancora testi. Apri un annuncio e premi «Scrivi la lettera», oppure scrivi un sollecito dalla pagina Candidature: <Link to="/">vai agli annunci</Link>.
            </p>
          )}
          <ul className="letter-items">
            {(letters ?? []).map((l) => (
              <li key={l.id}>
                <button className={`letter-item ${l.id === selectedId ? 'selected' : ''}`} onClick={() => setSelectedId(l.id)}>
                  <strong>{l.adTitle || 'Annuncio'}</strong>
                  <span className="muted small">
                    {[l.kind && l.kind !== 'COVER' ? LETTER_KINDS[l.kind] : null, l.adCompany, formatDateTime(l.createdAt)].filter(Boolean).join(' · ')}
                    {l.edited && ' · modificata'}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </section>

        <section className="card letters-editor" aria-live="polite">
          {selectedId ? (
            <Editor
              key={selectedId}
              id={selectedId}
              status={status}
              onChanged={reload}
              onDeleted={async () => {
                setSelectedId(null);
                await reload();
              }}
              onNewVersion={(id, k) => setParams({ ad: String(id), kind: k })}
            />
          ) : (
            <p className="muted">Scegli una lettera dall'elenco per leggerla, modificarla e copiarla.</p>
          )}
        </section>
      </div>
    </>
  );
}

function Generator({ adId, initialKind, status, onDone, onCancel }) {
  const [ad, setAd] = useState(null);
  const [kind, setKind] = useState(initialKind);
  const [language, setLanguage] = useState('it');
  const [tone, setTone] = useState('FORMAL');
  const [notes, setNotes] = useState('');
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);

  useEffect(() => {
    setAd(null);
    adsApi.get(adId).then(setAd).catch((e) => setMsg({ error: true, text: e.message }));
  }, [adId]);

  const blocked = aiBlockedReason(status);

  async function submit(e) {
    e.preventDefault();
    if (busy || !aiReady(status)) return;
    setBusy(true);
    setMsg(null);
    try {
      const letter = await lettersApi.generate({ adId, kind, language, tone, notes: notes.trim() || undefined });
      await onDone(letter);
    } catch (err) {
      setMsg({ error: true, text: err.message });
      setBusy(false);
    }
  }

  return (
    <form className="card stack-form generator" onSubmit={submit} aria-labelledby="gen-title">
      <h2 id="gen-title">{kind === 'COVER' ? 'Nuova lettera' : `Nuovo testo: ${LETTER_KINDS[kind].toLowerCase()}`}</h2>
      {ad ? (
        <p>
          Per l'annuncio <strong>{ad.title}</strong>
          {ad.company ? ` di ${ad.company}` : ''}. <Link to={`/ads/${ad.id}`}>Apri l'annuncio</Link>
        </p>
      ) : (
        <p className="muted">Caricamento dell'annuncio…</p>
      )}
      <p className="small muted">
        Del testo dell'annuncio il portale conserva solo un estratto: la lettera si basa su quello, sul tuo CV corrente e sul profilo. Se un'informazione
        non c'è, non viene inventata, ma può mancare.
      </p>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}

      <div className="generator-row">
        <div>
          <label htmlFor="g-kind">Tipo di testo</label>
          <select id="g-kind" value={kind} onChange={(e) => setKind(e.target.value)} disabled={busy}>
            {Object.entries(LETTER_KINDS).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </div>
        <div>
          <label htmlFor="g-lang">Lingua</label>
          <select id="g-lang" value={language} onChange={(e) => setLanguage(e.target.value)} disabled={busy}>
            {Object.entries(LETTER_LANGUAGES).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </div>
        <div>
          <label htmlFor="g-tone">Tono</label>
          <select id="g-tone" value={tone} onChange={(e) => setTone(e.target.value)} disabled={busy}>
            {Object.entries(LETTER_TONES).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </div>
      </div>

      <label htmlFor="g-notes">Indicazioni (facoltative)</label>
      <input id="g-notes" maxLength={500} value={notes} onChange={(e) => setNotes(e.target.value)} disabled={busy}
        placeholder={{
          COVER: "Es. Metti in evidenza l'esperienza con SQL",
          FOLLOW_UP: 'Es. Ho inviato la candidatura due settimane fa',
          THANK_YOU: 'Es. Abbiamo parlato del progetto con Spring Boot',
        }[kind]} />

      <div className="actions">
        <button type="submit" className="primary small" disabled={busy || !ad || !aiReady(status)}>
          {busy ? 'Scrittura in corso…' : kind === 'COVER' ? 'Genera la lettera' : 'Genera il testo'}
        </button>
        <button type="button" className="secondary small" onClick={onCancel} disabled={busy}>Annulla</button>
        {blocked && !busy && <span className="small muted">{blocked}</span>}
      </div>
      <p className="small muted">Ogni generazione conta come una richiesta della quota giornaliera. Può richiedere qualche decina di secondi.</p>
    </form>
  );
}

function Editor({ id, status, onChanged, onDeleted, onNewVersion }) {
  const [letter, setLetter] = useState(null);
  const [text, setText] = useState('');
  const [msg, setMsg] = useState(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    lettersApi
      .get(id)
      .then((l) => {
        setLetter(l);
        setText(l.content ?? '');
      })
      .catch((e) => setMsg({ error: true, text: e.message }));
  }, [id]);

  if (!letter) return msg ? <div className="alert" role="alert">{msg.text}</div> : <p className="muted">Caricamento…</p>;

  const dirty = text !== (letter.content ?? '');

  async function save() {
    setBusy(true);
    setMsg(null);
    try {
      const l = await lettersApi.update(id, text);
      setLetter(l);
      setText(l.content);
      setMsg({ text: 'Modifiche salvate' });
      onChanged();
    } catch (e) {
      setMsg({ error: true, text: e.message });
    } finally {
      setBusy(false);
    }
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(text);
      setMsg({ text: 'Testo copiato negli appunti' });
    } catch {
      setMsg({ error: true, text: 'Non riesco a copiare: seleziona il testo e copialo a mano' });
    }
  }

  function download() {
    const url = URL.createObjectURL(new Blob([text], { type: 'text/plain;charset=utf-8' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = letterFileName(letter);
    a.click();
    URL.revokeObjectURL(url);
  }

  async function remove() {
    if (!window.confirm('Eliminare questa lettera? L\'operazione non si può annullare.')) return;
    setBusy(true);
    try {
      await lettersApi.remove(id);
      await onDeleted();
    } catch (e) {
      setMsg({ error: true, text: e.message });
      setBusy(false);
    }
  }

  return (
    <>
      <h2>{letter.adTitle || 'Lettera'}{letter.adCompany ? ` · ${letter.adCompany}` : ''}</h2>
      <p className="muted small">
        {LETTER_KINDS[letter.kind] ?? LETTER_KINDS.COVER} · {LETTER_LANGUAGES[letter.language] ?? letter.language} · {LETTER_TONES[letter.tone] ?? letter.tone} · scritta il {formatDateTime(letter.createdAt)}
        {letter.edited && ' · modificata da te'}
        {!letter.fromCv && ' · senza CV (solo profilo)'}
      </p>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}
      <label htmlFor="letter-text" className="visually-hidden">Testo della lettera</label>
      <textarea id="letter-text" className="letter-text" rows={18} maxLength={8000} value={text} onChange={(e) => setText(e.target.value)} disabled={busy} />
      <p className="small muted">
        {wordCount(text)} parole{dirty && ' · modifiche non salvate'}. Controlla nomi, date e fatti: l'IA può sbagliare.
        {text.includes('[Nome e cognome]') && ' Imposta nome e cognome nel tuo profilo utente per firmare in automatico.'}
      </p>
      <div className="actions">
        <button className="primary small" onClick={save} disabled={busy || !dirty || !text.trim()}>Salva le modifiche</button>
        <button className="secondary small" onClick={copy} disabled={busy}>Copia</button>
        <button className="secondary small" onClick={download} disabled={busy}>Scarica .txt</button>
        {letter.adId && (
          <button className="secondary small" onClick={() => onNewVersion(letter.adId, letter.kind ?? 'COVER')} disabled={busy || !aiReady(status)}
            title={aiReady(status) ? 'Genera un\'altra versione per lo stesso annuncio' : aiBlockedReason(status)}>
            Nuova versione
          </button>
        )}
        <button className="danger small" onClick={remove} disabled={busy}>Elimina</button>
      </div>
    </>
  );
}
