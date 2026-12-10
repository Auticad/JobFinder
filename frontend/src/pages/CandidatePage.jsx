import { useCallback, useEffect, useRef, useState } from 'react';
import { candidateApi } from '../api/client.js';
import AiNotice, { useAiStatus } from '../components/AiNotice.jsx';
import CvReadabilityBox from '../components/CvReadabilityBox.jsx';
import { aiBlockedReason, aiReady } from '../aiUtils.js';
import { addAlias, cvFileProblem, formatSize, listToText, splitList } from '../candidateUtils.js';

const REMOTE_LABELS = { ANY: 'Indifferente', ONSITE: 'In sede', HYBRID: 'Ibrido', REMOTE: 'Da remoto' };

export default function CandidatePage() {
  const [cvs, setCvs] = useState(null);
  const [error, setError] = useState(null);

  const reload = useCallback(async () => {
    try {
      setCvs(await candidateApi.cvs());
    } catch (err) {
      setError(err.message);
    }
  }, []);

  useEffect(() => {
    reload();
  }, [reload]);

  return (
    <>
      <header className="page-header">
        <div>
          <h1>CV e profilo</h1>
          <p className="muted">Il tuo CV e le informazioni che descrivono la tua candidatura. Li vedi solo tu.</p>
        </div>
      </header>
      {error && <div className="alert" role="alert">{error}</div>}
      <div className="candidate-grid">
        <CvSection cvs={cvs} reload={reload} />
        <ProfileSection hasCv={Boolean(cvs?.some((c) => c.current))} />
        <PrivacySection onDeleted={reload} />
      </div>
    </>
  );
}

function CvSection({ cvs, reload }) {
  const [msg, setMsg] = useState(null);
  const [busy, setBusy] = useState(false);
  const [preview, setPreview] = useState(null); // { id, text }
  const input = useRef(null);

  async function onFile(e) {
    const file = e.target.files?.[0];
    e.target.value = '';
    setMsg(null);
    const problem = cvFileProblem(file);
    if (problem) return setMsg({ error: true, text: problem });
    setBusy(true);
    try {
      const res = await candidateApi.uploadCv(file);
      const extra = res.truncated ? ' Il CV è molto lungo: per le analisi si useranno i primi 60.000 caratteri.' : '';
      setMsg({
        text: (res.duplicate
          ? 'Questo file era già stato caricato: è tornato a essere il CV corrente.'
          : 'CV caricato e impostato come corrente.') + extra,
      });
      setPreview(null);
      await reload();
    } catch (err) {
      setMsg({ error: true, text: err.message });
    } finally {
      setBusy(false);
    }
  }

  async function run(action, okText) {
    setMsg(null);
    setBusy(true);
    try {
      await action();
      if (okText) setMsg({ text: okText });
      await reload();
    } catch (err) {
      setMsg({ error: true, text: err.message });
    } finally {
      setBusy(false);
    }
  }

  async function togglePreview(id) {
    if (preview?.id === id) return setPreview(null);
    try {
      const { text } = await candidateApi.cvText(id);
      setPreview({ id, text });
    } catch (err) {
      setMsg({ error: true, text: err.message });
    }
  }

  function remove(cv) {
    if (!window.confirm(`Eliminare "${cv.filename}"? L'operazione non si può annullare.`)) return;
    setPreview(null);
    run(() => candidateApi.deleteCv(cv.id), 'CV eliminato.');
  }

  const current = cvs?.find((c) => c.current);

  return (
    <section className="card candidate-wide" aria-labelledby="cv-title">
      <div className="card-head">
        <div>
          <h2 id="cv-title">Il mio CV</h2>
          <p className="muted small">PDF o DOCX, al massimo 5 MB. Il file è conservato cifrato; il CV corrente è quello usato per le analisi.</p>
        </div>
        <div>
          <input
            ref={input}
            type="file"
            accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            onChange={onFile}
            hidden
            aria-label="Scegli il file del CV"
          />
          <button type="button" className="primary small" disabled={busy} onClick={() => input.current?.click()}>
            {busy ? 'Attendi…' : 'Carica un CV'}
          </button>
        </div>
      </div>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}
      {cvs === null ? (
        <p className="muted">Caricamento…</p>
      ) : cvs.length === 0 ? (
        <p className="muted">Non hai ancora caricato un CV.</p>
      ) : (
        <ul className="cv-list">
          {cvs.map((cv) => (
            <li key={cv.id} className={cv.current ? 'cv-item current' : 'cv-item'}>
              <div className="cv-main">
                <strong>{cv.filename}</strong>{' '}
                {cv.current && <span className="tag-current">Corrente</span>}
                <div className="muted small">
                  {cv.type} · {formatSize(cv.sizeBytes)} · caricato il {new Date(cv.createdAt).toLocaleString('it-IT')}
                </div>
              </div>
              <div className="cv-actions">
                <button type="button" className="secondary small" onClick={() => togglePreview(cv.id)}>
                  {preview?.id === cv.id ? 'Chiudi testo' : 'Vedi testo'}
                </button>
                <a className="secondary small link-button" href={candidateApi.cvFileUrl(cv.id)} download>
                  Scarica
                </a>
                {!cv.current && (
                  <button type="button" className="secondary small" disabled={busy}
                    onClick={() => run(() => candidateApi.setCurrentCv(cv.id), 'CV corrente cambiato.')}>
                    Usa questo
                  </button>
                )}
                <button type="button" className="danger small" disabled={busy} onClick={() => remove(cv)}>
                  Elimina
                </button>
              </div>
              {preview?.id === cv.id && (
                <pre className="cv-text" aria-label="Testo estratto dal CV">{preview.text}</pre>
              )}
            </li>
          ))}
        </ul>
      )}
      <p className="field-hint">
        Controlla il testo estratto: è quello che vedranno le analisi. Un PDF scansionato (immagine) non ha testo e non viene accettato.
      </p>
      {current && <CvReadabilityBox key={current.id} cvId={current.id} />}
    </section>
  );
}

const EMPTY = {
  headline: '', summary: '', experience: '', skills: '', languages: '', yearsExperience: '',
  desiredRoles: '', desiredLocations: '', remotePreference: 'ANY',
};

function ProfileSection({ hasCv }) {
  const [form, setForm] = useState(null);
  const [msg, setMsg] = useState(null);
  const [saving, setSaving] = useState(false);
  const [drafting, setDrafting] = useState(false);
  const [draftInfo, setDraftInfo] = useState(null);
  const [aliases, setAliases] = useState(null);
  const [aliasLoading, setAliasLoading] = useState(false);
  const { status, error: statusError, refresh, setStatus } = useAiStatus();

  useEffect(() => {
    candidateApi
      .profile()
      .then((p) =>
        setForm({
          headline: p.headline ?? '',
          summary: p.summary ?? '',
          experience: p.experience ?? '',
          skills: listToText(p.skills),
          languages: listToText(p.languages),
          yearsExperience: p.yearsExperience ?? '',
          desiredRoles: listToText(p.desiredRoles),
          desiredLocations: listToText(p.desiredLocations),
          remotePreference: p.remotePreference ?? 'ANY',
        }),
      )
      .catch((err) => {
        setForm(EMPTY);
        setMsg({ error: true, text: err.message });
      });
  }, []);

  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));

  /** Propone una bozza dal CV corrente: la inserisce nel modulo senza salvarla, così la controlli tu. */
  async function proposeDraft() {
    setMsg(null);
    const hasContent = [form.headline, form.summary, form.experience, form.skills, form.languages, form.yearsExperience]
      .some((v) => String(v ?? '').trim() !== '');
    if (hasContent && !window.confirm('I campi che la bozza compila (titolo, riepilogo, esperienze, competenze, lingue, anni) verranno sostituiti nel modulo. Non viene salvato nulla finché non premi «Salva il profilo». Continuare?')) {
      return;
    }
    setDrafting(true);
    try {
      const d = await candidateApi.draftProfile();
      // si sostituiscono solo i campi per cui la bozza ha un valore: il resto del modulo non si svuota
      setForm((f) => ({
        ...f,
        headline: d.headline || f.headline,
        summary: d.summary || f.summary,
        experience: d.experience || f.experience,
        skills: d.skills?.length ? listToText(d.skills) : f.skills,
        languages: d.languages?.length ? listToText(d.languages) : f.languages,
        yearsExperience: d.yearsExperience ?? f.yearsExperience,
      }));
      setDraftInfo(d.cvFilename);
      await refresh();
    } catch (err) {
      setMsg({ error: true, text: err.message });
      setDraftInfo(null);
    } finally {
      setDrafting(false);
    }
  }

  async function loadAliases() {
    setAliasLoading(true);
    setMsg(null);
    try {
      setAliases(await candidateApi.aliasSuggestions());
    } catch (err) {
      setMsg({ error: true, text: err.message });
    } finally {
      setAliasLoading(false);
    }
  }

  function acceptAlias(s) {
    const next = addAlias(form.skills, s.skill, s.alias);
    if (next === null) {
      setMsg({ error: true, text: `Non posso aggiungere «${s.alias}» a «${s.skill}»: la competenza non c'è più nel modulo, l'alias c'è già o ce ne sono già 6.` });
      return;
    }
    setMsg(null);
    setForm((f) => ({ ...f, skills: next }));
    setAliases((a) => ({ ...a, suggestions: a.suggestions.filter((x) => x !== s) }));
  }

  async function submit(e) {
    e.preventDefault();
    setMsg(null);
    const years = form.yearsExperience === '' ? null : Number(form.yearsExperience);
    if (years !== null && (!Number.isInteger(years) || years < 0 || years > 60)) {
      return setMsg({ error: true, text: 'Gli anni di esperienza devono essere un numero intero tra 0 e 60' });
    }
    setSaving(true);
    try {
      await candidateApi.saveProfile({
        headline: form.headline,
        summary: form.summary,
        experience: form.experience,
        skills: splitList(form.skills),
        languages: splitList(form.languages),
        yearsExperience: years,
        desiredRoles: splitList(form.desiredRoles),
        desiredLocations: splitList(form.desiredLocations),
        remotePreference: form.remotePreference,
      });
      setMsg({ text: 'Profilo salvato' });
    } catch (err) {
      setMsg({ error: true, text: err.message });
    } finally {
      setSaving(false);
    }
  }

  if (!form) return <section className="card candidate-wide"><p className="muted">Caricamento…</p></section>;

  return (
    <form className="card stack-form candidate-wide" onSubmit={submit} noValidate aria-labelledby="profile-title">
      <h2 id="profile-title">Profilo candidato</h2>
      <p className="muted small">Lo compili tu: nessuna informazione viene presa dal CV senza che tu la veda e la confermi.</p>

      <div className="draft-box">
        <h3>Bozza dal CV</h3>
        <p className="small muted">
          L'IA legge il tuo CV corrente e propone titolo, riepilogo, esperienze, competenze, lingue e anni di esperienza. Le preferenze (ruoli, località,
          remoto) non si ricavano dal CV e restano come le hai scritte. La bozza compare nel modulo e <strong>non viene salvata</strong> finché non la confermi.
        </p>
        <AiNotice status={status} error={statusError} onChange={setStatus} />
        <div className="actions">
          <button type="button" className="secondary small" onClick={proposeDraft}
            disabled={drafting || saving || !hasCv || !aiReady(status)}>
            {drafting ? 'Lettura del CV in corso…' : 'Proponi una bozza dal CV'}
          </button>
          {!hasCv && <span className="small muted">Carica prima un CV.</span>}
          {hasCv && !aiReady(status) && status && <span className="small muted">{aiBlockedReason(status)}</span>}
        </div>
        {draftInfo && (
          <div className="notice" role="status">
            Bozza dal CV «{draftInfo}» inserita nel modulo. Controllala e correggila: può contenere errori. Il profilo non è cifrato, quindi togli
            eventuali recapiti. Per tenerla premi «Salva il profilo».
          </div>
        )}
      </div>

      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}

      <label htmlFor="c-headline">Titolo professionale</label>
      <input id="c-headline" maxLength={200} value={form.headline} onChange={set('headline')} disabled={saving}
        placeholder="Es. Sviluppatore backend Java" />

      <label htmlFor="c-summary">Riepilogo</label>
      <textarea id="c-summary" rows={4} maxLength={3000} value={form.summary} onChange={set('summary')} disabled={saving} />

      <label htmlFor="c-experience">Esperienze</label>
      <textarea id="c-experience" rows={6} maxLength={8000} value={form.experience} onChange={set('experience')} disabled={saving}
        placeholder="Ruoli, aziende, periodi e risultati principali" />

      <label htmlFor="c-skills">Competenze</label>
      <input id="c-skills" value={form.skills} onChange={set('skills')} disabled={saving} placeholder="Java, Spring Boot, Power BI | PowerBI" />
      <p className="field-hint">
        Separate da virgola, massimo 40 voci. Dopo il simbolo | puoi aggiungere fino a 6 alias, cioè altri modi in cui la competenza può comparire
        in un annuncio (esempio: <code>Power BI | PowerBI | Microsoft Power BI</code>). Gli alias servono solo al confronto nel portale e non vengono
        inviati ai servizi di IA.
      </p>

      <div className="draft-box">
        <h3>Alias suggeriti</h3>
        <p className="small muted">
          Cerca negli annunci che vedi le varianti note delle tue competenze (per esempio «PowerBI» per «Power BI») che oggi non vengono riconosciute.
          Non usa l'IA e non invia nulla all'esterno; calcola sul profilo <strong>salvato</strong>. L'alias accettato entra nel modulo e vale
          solo dopo «Salva il profilo».
        </p>
        <div className="actions">
          <button type="button" className="secondary small" onClick={loadAliases} disabled={aliasLoading || saving}>
            {aliasLoading ? 'Ricerca in corso…' : 'Suggerisci alias'}
          </button>
        </div>
        {aliases && (
          <div role="status">
            <p className="small muted">Annunci analizzati: {aliases.adsAnalyzed}.</p>
            {aliases.suggestions.length > 0 && (
              <ul className="plain-list">
                {aliases.suggestions.map((s) => (
                  <li key={`${s.skill}/${s.alias}`}>
                    <strong>{s.skill}</strong> → <code>{s.alias}</code>{' '}
                    <span className="small muted">
                      (la troverebbe in {s.newAds} {s.newAds === 1 ? 'annuncio' : 'annunci'} in più{s.example ? `, per esempio: «${s.example}»` : ''})
                    </span>{' '}
                    <button type="button" className="secondary small" onClick={() => acceptAlias(s)} disabled={saving}>Aggiungi</button>
                  </li>
                ))}
              </ul>
            )}
            {aliases.notes.map((n) => <p key={n} className="small muted">{n}</p>)}
          </div>
        )}
      </div>

      <label htmlFor="c-languages">Lingue</label>
      <input id="c-languages" value={form.languages} onChange={set('languages')} disabled={saving} placeholder="Italiano, Inglese B2" />

      <label htmlFor="c-years">Anni di esperienza</label>
      <input id="c-years" type="number" min="0" max="60" value={form.yearsExperience} onChange={set('yearsExperience')} disabled={saving} />

      <label htmlFor="c-roles">Ruoli desiderati</label>
      <input id="c-roles" value={form.desiredRoles} onChange={set('desiredRoles')} disabled={saving} placeholder="Backend developer, Data analyst" />

      <label htmlFor="c-locations">Località desiderate</label>
      <input id="c-locations" value={form.desiredLocations} onChange={set('desiredLocations')} disabled={saving} placeholder="Milano, Monza" />

      <label htmlFor="c-remote">Lavoro da remoto</label>
      <select id="c-remote" value={form.remotePreference} onChange={set('remotePreference')} disabled={saving}>
        {Object.entries(REMOTE_LABELS).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
      </select>

      <div className="actions">
        <button type="submit" className="primary small" disabled={saving}>{saving ? 'Salvataggio…' : 'Salva il profilo'}</button>
      </div>
    </form>
  );
}

function PrivacySection({ onDeleted }) {
  const [msg, setMsg] = useState(null);
  const [busy, setBusy] = useState(false);

  async function deleteAll() {
    const ok = window.confirm(
      'Eliminare tutti i tuoi CV, il profilo candidato, le lettere e le valutazioni generate? Il tuo account e i robot restano. L\'operazione non si può annullare.',
    );
    if (!ok) return;
    setBusy(true);
    setMsg(null);
    try {
      await candidateApi.deleteAll();
      setMsg({ text: 'Dati del candidato eliminati. Ricarica la pagina per vedere il profilo vuoto.' });
      await onDeleted();
    } catch (err) {
      setMsg({ error: true, text: err.message });
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="card candidate-wide" aria-labelledby="privacy-title">
      <h2 id="privacy-title">Dati e privacy</h2>
      <p className="muted small">
        I CV sono cifrati e leggibili solo da te. Eliminarli cancella anche le risposte dell'IA già in memoria per il tuo account.
      </p>
      {msg && <div className={msg.error ? 'alert' : 'notice'} role={msg.error ? 'alert' : 'status'}>{msg.text}</div>}
      <button type="button" className="danger small" disabled={busy} onClick={deleteAll}>
        Elimina tutti i miei dati di candidato
      </button>
    </section>
  );
}
