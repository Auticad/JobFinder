import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { adsApi, cvVersionsApi } from '../api/client.js';
import AiNotice, { useAiStatus } from '../components/AiNotice.jsx';
import { LETTER_LANGUAGES, aiBlockedReason, aiReady, wordCount } from '../aiUtils.js';
import { CV_MAX_CHARS, CV_NOTES_MAX, generateProblem, parseCvBlocks, reportHasNotes, versionMeta } from '../cvVersionsUtils.js';
import { formatDateTime } from '../labels.js';

export default function CvVersionsPage() {
  const [params, setParams] = useSearchParams();
  const adParam = params.get('ad');
  const newParam = params.get('new');
  const { status, error: statusError, refresh, setStatus } = useAiStatus();
  const [versions, setVersions] = useState(null);
  const [selectedId, setSelectedId] = useState(null);
  const [error, setError] = useState(null);
  const [notice, setNotice] = useState(null);
  const [busy, setBusy] = useState(false);

  const reload = useCallback(async () => {
    try {
      setVersions(await cvVersionsApi.list());
    } catch (e) {
      setError(e.message);
    }
  }, []);

  useEffect(() => {
    reload();
  }, [reload]);

  // dalla scheda di un annuncio si arriva con ?ad=ID; con ?new=1 si parte da zero con le sole indicazioni
  const adId = adParam && /^\d+$/.test(adParam) ? Number(adParam) : null;
  const showGenerator = adId !== null || newParam === '1';

  async function copyCurrent() {
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const v = await cvVersionsApi.create({ title: 'Copia del CV' });
      await reload();
      setSelectedId(v.id);
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <header className="page-header">
        <div>
          <h1>CV adattati</h1>
          <p className="muted">
            Versioni del tuo CV adattate a un annuncio o alle tue indicazioni. L'IA riordina e riformula ciò che c'è già nel CV e nel profilo: non deve aggiungere nulla.
            Ogni versione si modifica a mano e si scarica in DOCX o PDF.
          </p>
        </div>
        <div className="header-side">
          <button className="secondary" onClick={() => setParams({ new: '1' })} disabled={busy}>Nuova versione</button>
          <button className="secondary" onClick={copyCurrent} disabled={busy} title="Crea una copia modificabile del CV corrente, senza IA">
            Copia del CV corrente
          </button>
        </div>
      </header>
      {error && <div className="alert" role="alert">{error}</div>}
      {notice && <div className="notice" role="status">{notice}</div>}
      <AiNotice status={status} error={statusError} onChange={setStatus} />

      {showGenerator && (
        <Generator
          adId={adId}
          status={status}
          onDone={async (v) => {
            await Promise.all([reload(), refresh()]);
            setSelectedId(v.id);
            setParams({}, { replace: true });
          }}
          onCancel={() => setParams({}, { replace: true })}
        />
      )}

      <div className="letters-grid">
        <section className="card letters-list" aria-labelledby="cvv-list-title">
          <h2 id="cvv-list-title">Le tue versioni</h2>
          {!versions && <p className="muted">Caricamento…</p>}
          {versions && versions.length === 0 && (
            <p className="muted small">
              Nessuna versione. Apri un annuncio e premi «Adatta il CV», oppure premi «Nuova versione» e scrivi che cosa vuoi mettere in evidenza: <Link to="/">vai agli annunci</Link>.
            </p>
          )}
          <ul className="letter-items">
            {(versions ?? []).map((v) => (
              <li key={v.id}>
                <button className={`letter-item ${v.id === selectedId ? 'selected' : ''}`} onClick={() => setSelectedId(v.id)}>
                  <strong>{v.title}</strong>
                  <span className="muted small">{versionMeta(v, formatDateTime)}</span>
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
              onChanged={reload}
              onDeleted={async () => {
                setSelectedId(null);
                await reload();
              }}
            />
          ) : (
            <p className="muted">Scegli una versione dall'elenco per leggerla, modificarla e scaricarla.</p>
          )}
        </section>
      </div>
    </>
  );
}

function Generator({ adId, status, onDone, onCancel }) {
  const [ad, setAd] = useState(null);
  const [language, setLanguage] = useState('it');
  const [title, setTitle] = useState('');
  const [notes, setNotes] = useState('');
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);

  useEffect(() => {
    setAd(null);
    if (adId) adsApi.get(adId).then(setAd).catch((e) => setMsg({ error: true, text: e.message }));
  }, [adId]);

  const blocked = aiBlockedReason(status);
  const problem = generateProblem({ adId, notes });

  async function submit(e) {
    e.preventDefault();
    if (busy || problem || !aiReady(status)) return;
    setBusy(true);
    setMsg(null);
    try {
      const v = await cvVersionsApi.generate({
        adId: adId ?? undefined,
        language,
        title: title.trim() || undefined,
        notes: notes.trim() || undefined,
      });
      await onDone(v);
    } catch (err) {
      setMsg({ error: true, text: err.message });
      setBusy(false);
    }
  }

  return (
    <form className="card stack-form generator" onSubmit={submit} aria-labelledby="cvg-title">
      <h2 id="cvg-title">Nuova versione del CV</h2>
      {adId ? (
        ad ? (
          <p>
            Per l'annuncio <strong>{ad.title}</strong>
            {ad.company ? ` di ${ad.company}` : ''}. <Link to={`/ads/${ad.id}`}>Apri l'annuncio</Link>
          </p>
        ) : (
          <p className="muted">Caricamento dell'annuncio…</p>
        )
      ) : (
        <p>Senza annuncio: l'IA segue le tue indicazioni.</p>
      )}
      <p className="small muted">
        Il punto di partenza è il tuo CV corrente (o il profilo, se non hai un CV). Dell'annuncio il portale usa la descrizione raccolta o un estratto.
        Quello che il CV non dimostra non viene aggiunto: finisce nell'elenco dei requisiti non coperti.
      </p>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}

      <div className="generator-row">
        <div>
          <label htmlFor="cvg-lang">Lingua del CV</label>
          <select id="cvg-lang" value={language} onChange={(e) => setLanguage(e.target.value)} disabled={busy}>
            {Object.entries(LETTER_LANGUAGES).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </div>
        <div>
          <label htmlFor="cvg-title-in">Titolo (facoltativo)</label>
          <input id="cvg-title-in" maxLength={120} value={title} onChange={(e) => setTitle(e.target.value)} disabled={busy}
            placeholder={adId ? "Es. CV per Acme" : 'Es. Taglio tecnico'} />
        </div>
      </div>

      <label htmlFor="cvg-notes">Indicazioni {adId ? '(facoltative)' : ''}</label>
      <textarea id="cvg-notes" rows={3} maxLength={CV_NOTES_MAX} value={notes} onChange={(e) => setNotes(e.target.value)} disabled={busy}
        placeholder={adId ? "Es. Metti in evidenza l'esperienza con SQL e accorcia la parte sul commercio" : 'Es. Taglio più tecnico, una sola pagina, prima i progetti con Java'} />

      <div className="actions">
        <button type="submit" className="primary small" disabled={busy || !!problem || !aiReady(status) || (adId !== null && !ad)}>
          {busy ? 'Adattamento in corso…' : 'Adatta il CV con l\'IA'}
        </button>
        <button type="button" className="secondary small" onClick={onCancel} disabled={busy}>Annulla</button>
        {!busy && (problem || blocked) && <span className="small muted">{problem || blocked}</span>}
      </div>
      <p className="small muted">Ogni adattamento conta come una richiesta della quota giornaliera. Può richiedere qualche decina di secondi.</p>
    </form>
  );
}

function Editor({ id, onChanged, onDeleted }) {
  const [version, setVersion] = useState(null);
  const [title, setTitle] = useState('');
  const [text, setText] = useState('');
  const [preview, setPreview] = useState(false);
  const [msg, setMsg] = useState(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    cvVersionsApi
      .get(id)
      .then((v) => {
        setVersion(v);
        setTitle(v.title);
        setText(v.content ?? '');
      })
      .catch((e) => setMsg({ error: true, text: e.message }));
  }, [id]);

  if (!version) return msg ? <div className="alert" role="alert">{msg.text}</div> : <p className="muted">Caricamento…</p>;

  const dirty = text !== (version.content ?? '') || title.trim() !== version.title;
  const valid = text.trim() && title.trim();

  async function save() {
    setBusy(true);
    setMsg(null);
    try {
      const v = await cvVersionsApi.update(id, { title: title.trim(), content: text });
      setVersion(v);
      setTitle(v.title);
      setText(v.content);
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

  async function remove() {
    if (!window.confirm('Eliminare questa versione del CV? L\'operazione non si può annullare.')) return;
    setBusy(true);
    try {
      await cvVersionsApi.remove(id);
      await onDeleted();
    } catch (e) {
      setMsg({ error: true, text: e.message });
      setBusy(false);
    }
  }

  const report = version.report;
  return (
    <>
      <label htmlFor="cvv-title" className="visually-hidden">Titolo della versione</label>
      <input id="cvv-title" className="cvv-title" maxLength={120} value={title} onChange={(e) => setTitle(e.target.value)} disabled={busy} />
      <p className="muted small">
        {versionMeta(version, formatDateTime)}
        {version.language && ` · ${LETTER_LANGUAGES[version.language] ?? version.language}`}
        {version.adId && <> · <Link to={`/ads/${version.adId}`}>annuncio</Link></>}
        {!version.adId && version.adTitle && ` · annuncio eliminato: ${version.adTitle}`}
      </p>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}

      {reportHasNotes(report) && <Report report={report} />}

      <div className="cvv-tabs" role="tablist" aria-label="Modifica o anteprima">
        <button role="tab" aria-selected={!preview} className={!preview ? 'active' : ''} onClick={() => setPreview(false)}>Testo</button>
        <button role="tab" aria-selected={preview} className={preview ? 'active' : ''} onClick={() => setPreview(true)}>Anteprima</button>
      </div>
      {preview ? <Preview text={text} /> : (
        <>
          <label htmlFor="cvv-text" className="visually-hidden">Testo del CV</label>
          <textarea id="cvv-text" className="letter-text cvv-text" rows={22} maxLength={CV_MAX_CHARS} value={text}
            onChange={(e) => setText(e.target.value)} disabled={busy} spellCheck={false} />
          <p className="small muted">
            Formato: «# » il nome, «## » il titolo di una sezione, «- » una voce di elenco. {wordCount(text)} parole{dirty && ' · modifiche non salvate'}.
          </p>
        </>
      )}

      <div className="actions">
        <button className="primary small" onClick={save} disabled={busy || !dirty || !valid}>Salva le modifiche</button>
        <DownloadButton id={id} format="docx" label="Scarica DOCX" hint="Scarica in formato Word" dirty={dirty} />
        <DownloadButton id={id} format="pdf" label="Scarica PDF" hint="Scarica in formato PDF" dirty={dirty} />
        <button className="secondary small" onClick={copy} disabled={busy}>Copia</button>
        <button className="danger small" onClick={remove} disabled={busy}>Elimina</button>
      </div>
      <p className="small muted">
        Il PDF usa un carattere standard: alcuni simboli particolari (emoji, frecce) vengono sostituiti. Con il DOCX puoi rifinire l'aspetto in Word.
      </p>
    </>
  );
}

/** Il file contiene il testo salvato: con modifiche in sospeso il pulsante è spento e dice perché. */
function DownloadButton({ id, format, label, hint, dirty }) {
  if (dirty) {
    return <button className="secondary small" disabled title="Salva prima le modifiche: il file contiene il testo salvato">{label}</button>;
  }
  return <a className="button secondary small" href={cvVersionsApi.exportUrl(id, format)} title={hint}>{label}</a>;
}

function Report({ report }) {
  return (
    <div className="cvv-report">
      {report.warnings?.length > 0 && (
        <div className="cvv-warn" role="note">
          <strong>Da controllare:</strong> questi numeri compaiono nel CV adattato ma non nel tuo CV né nel profilo: {report.warnings.join(', ')}.
          Se non sono giusti, correggili o toglili.
        </div>
      )}
      {report.changes?.length > 0 && (
        <details>
          <summary>Che cosa è cambiato ({report.changes.length})</summary>
          <ul>{report.changes.map((c, i) => <li key={i}>{c}</li>)}</ul>
        </details>
      )}
      {report.gaps?.length > 0 && (
        <details>
          <summary>Requisiti non coperti dal tuo CV ({report.gaps.length})</summary>
          <ul>{report.gaps.map((g, i) => <li key={i}>{g}</li>)}</ul>
          <p className="small muted">Non sono stati aggiunti al CV: se hai davvero queste competenze, scrivile tu nel testo.</p>
        </details>
      )}
    </div>
  );
}

function Preview({ text }) {
  const blocks = parseCvBlocks(text);
  return (
    <div className="cvv-preview" aria-label="Anteprima del CV">
      {blocks.map((b, i) => {
        if (b.type === 'blank') return <div key={i} className="cvv-gap" />;
        if (b.type === 'title') return <h3 key={i} className="cvv-name">{b.text}</h3>;
        if (b.type === 'heading') return <h4 key={i} className="cvv-heading">{b.text}</h4>;
        if (b.type === 'bullet') return <p key={i} className="cvv-bullet">{b.text}</p>;
        return <p key={i}>{b.text}</p>;
      })}
    </div>
  );
}
