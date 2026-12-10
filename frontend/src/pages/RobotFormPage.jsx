import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { geoApi, robotsApi, sourcesApi } from '../api/client.js';
import { CONTRACT_TYPES, EXPERIENCE_LEVELS, FREQUENCIES, REMOTE_OPTIONS } from '../labels.js';

const EMPTY = {
  name: '',
  keywords: '',
  excludedKeywords: '',
  countryCode: 'IT',
  regionId: '',
  provinceId: '',
  remoteOption: 'ANY',
  contractType: '',
  experienceLevel: '',
  minSalary: '',
  frequency: 'DAILY',
  active: true,
  sources: null, // null = non ancora inizializzate (nuovo robot: tutte selezionate)
  sites: [],
};

let tempId = 0;
const newSite = () => ({ key: `new-${++tempId}`, id: null, url: '', label: '', enabled: true });

export default function RobotFormPage() {
  const { id } = useParams();
  const isNew = !id;
  const navigate = useNavigate();

  const [form, setForm] = useState(EMPTY);
  const [countries, setCountries] = useState([]);
  const [regions, setRegions] = useState([]);
  const [provinces, setProvinces] = useState([]);
  const [sources, setSources] = useState([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  // Dati iniziali: paesi, fonti ed eventualmente il robot da modificare
  useEffect(() => {
    let cancelled = false;
    Promise.all([geoApi.countries(), sourcesApi.list(), isNew ? null : robotsApi.get(id)])
      .then(([c, all, robot]) => {
        if (cancelled) return;
        // "Siti monitorati" non è una casella: si usa aggiungendo siti al robot
        const s = all.filter((x) => !x.siteReader);
        setCountries(c);
        setSources(s);
        if (robot) {
          setForm({
            name: robot.name,
            keywords: robot.keywords,
            excludedKeywords: robot.excludedKeywords ?? '',
            countryCode: robot.country?.code ?? '',
            regionId: robot.region?.id ?? '',
            provinceId: robot.province?.id ?? '',
            remoteOption: robot.remoteOption,
            contractType: robot.contractType ?? '',
            experienceLevel: robot.experienceLevel ?? '',
            minSalary: robot.minSalary ?? '',
            frequency: robot.frequency,
            active: robot.active,
            sources: robot.sources,
            sites: robot.sites.map((site) => ({ ...site, key: `s-${site.id}`, label: site.label ?? '' })),
          });
        } else {
          setForm((f) => ({ ...f, sources: s.map((x) => x.code) }));
        }
      })
      .catch((e) => setError(e.message))
      .finally(() => !cancelled && setLoading(false));
    return () => {
      cancelled = true;
    };
  }, [id, isNew]);

  // Regioni del paese scelto
  useEffect(() => {
    if (!form.countryCode) {
      setRegions([]);
      return;
    }
    geoApi.regions(form.countryCode).then(setRegions).catch(() => setRegions([]));
  }, [form.countryCode]);

  // Province della regione scelta
  useEffect(() => {
    if (!form.regionId) {
      setProvinces([]);
      return;
    }
    geoApi.provinces(form.regionId).then(setProvinces).catch(() => setProvinces([]));
  }, [form.regionId]);

  const set = (field) => (e) => {
    const value = e.target.type === 'checkbox' ? e.target.checked : e.target.value;
    setForm((f) => ({ ...f, [field]: value }));
  };

  const setCountry = (e) => setForm((f) => ({ ...f, countryCode: e.target.value, regionId: '', provinceId: '' }));
  const setRegion = (e) => setForm((f) => ({ ...f, regionId: e.target.value, provinceId: '' }));

  const toggleSource = (code) =>
    setForm((f) => ({
      ...f,
      sources: f.sources.includes(code) ? f.sources.filter((c) => c !== code) : [...f.sources, code],
    }));

  const updateSite = (key, field, value) =>
    setForm((f) => ({ ...f, sites: f.sites.map((s) => (s.key === key ? { ...s, [field]: value } : s)) }));
  const addSite = () => setForm((f) => ({ ...f, sites: [...f.sites, newSite()] }));
  const removeSite = (key) => setForm((f) => ({ ...f, sites: f.sites.filter((s) => s.key !== key) }));

  async function handleSubmit(e) {
    e.preventDefault();
    setError('');
    const sites = form.sites.filter((s) => s.url.trim() !== '');
    const payload = {
      name: form.name,
      keywords: form.keywords,
      excludedKeywords: form.excludedKeywords || null,
      countryCode: form.countryCode || null,
      regionId: form.regionId ? Number(form.regionId) : null,
      provinceId: form.provinceId ? Number(form.provinceId) : null,
      remoteOption: form.remoteOption,
      contractType: form.contractType || null,
      experienceLevel: form.experienceLevel || null,
      minSalary: form.minSalary === '' ? null : Number(form.minSalary),
      frequency: form.frequency,
      active: form.active,
      sources: form.sources ?? [],
      sites: sites.map((s) => ({ id: s.id, url: s.url, label: s.label || null, enabled: s.enabled })),
    };
    setSaving(true);
    try {
      if (isNew) await robotsApi.create(payload);
      else await robotsApi.update(id, payload);
      navigate('/robots');
    } catch (err) {
      setError(err.message);
      window.scrollTo({ top: 0, behavior: 'smooth' });
    } finally {
      setSaving(false);
    }
  }

  if (loading) return <p className="muted">Caricamento…</p>;

  return (
    <>
      <header className="page-header">
        <div>
          <Link to="/robots" className="back-link">
            ← I miei robot
          </Link>
          <h1>{isNew ? 'Nuovo robot' : `Modifica robot`}</h1>
        </div>
      </header>

      {error && <div className="alert">{error}</div>}

      <form className="form" onSubmit={handleSubmit} noValidate>
        <section className="card">
          <h2>Cosa cercare</h2>
          <div className="field">
            <label htmlFor="name">Nome del robot *</label>
            <input id="name" value={form.name} onChange={set('name')} maxLength={100} placeholder="Es. Java Developer Milano" />
          </div>
          <div className="field">
            <label htmlFor="keywords">Parole chiave della posizione *</label>
            <input id="keywords" value={form.keywords} onChange={set('keywords')} maxLength={255} placeholder="Es. Java Developer" />
          </div>
          <div className="field">
            <label htmlFor="excluded">Parole da escludere</label>
            <input
              id="excluded"
              value={form.excludedKeywords}
              onChange={set('excludedKeywords')}
              maxLength={255}
              placeholder="Es. stage, senior (separate da virgola)"
            />
            <small className="muted">Gli annunci che contengono queste parole nel titolo verranno scartati.</small>
          </div>
        </section>

        <section className="card">
          <h2>Dove</h2>
          <div className="grid-3">
            <div className="field">
              <label htmlFor="country">Paese</label>
              <select id="country" value={form.countryCode} onChange={setCountry}>
                <option value="">Qualsiasi paese</option>
                {countries.map((c) => (
                  <option key={c.code} value={c.code}>
                    {c.name}
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <label htmlFor="region">Regione</label>
              <select id="region" value={form.regionId} onChange={setRegion} disabled={regions.length === 0}>
                <option value="">{regions.length ? 'Tutte le regioni' : '—'}</option>
                {regions.map((r) => (
                  <option key={r.id} value={r.id}>
                    {r.name}
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <label htmlFor="province">Provincia</label>
              <select id="province" value={form.provinceId} onChange={set('provinceId')} disabled={!form.regionId}>
                <option value="">{form.regionId ? 'Tutte le province' : '—'}</option>
                {provinces.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name} ({p.code})
                  </option>
                ))}
              </select>
            </div>
          </div>
          <div className="field">
            <span className="label">Lavoro da remoto</span>
            <div className="radio-row">
              {Object.entries(REMOTE_OPTIONS).map(([value, label]) => (
                <label key={value} className="radio">
                  <input
                    type="radio"
                    name="remote"
                    value={value}
                    checked={form.remoteOption === value}
                    onChange={set('remoteOption')}
                  />
                  {label}
                </label>
              ))}
            </div>
          </div>
        </section>

        <section className="card">
          <h2>Filtri</h2>
          <div className="grid-3">
            <div className="field">
              <label htmlFor="contract">Tipo di contratto</label>
              <select id="contract" value={form.contractType} onChange={set('contractType')}>
                <option value="">Qualsiasi</option>
                {Object.entries(CONTRACT_TYPES).map(([v, l]) => (
                  <option key={v} value={v}>
                    {l}
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <label htmlFor="experience">Esperienza</label>
              <select id="experience" value={form.experienceLevel} onChange={set('experienceLevel')}>
                <option value="">Qualsiasi</option>
                {Object.entries(EXPERIENCE_LEVELS).map(([v, l]) => (
                  <option key={v} value={v}>
                    {l}
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <label htmlFor="salary">Stipendio minimo (RAL €)</label>
              <input id="salary" type="number" min="0" step="1000" value={form.minSalary} onChange={set('minSalary')} placeholder="Es. 30000" />
            </div>
          </div>
        </section>

        <section className="card">
          <h2>Fonti</h2>
          <p className="muted small">Portali e aggregatori da interrogare.</p>
          <div className="source-list">
            {sources.map((s) => (
              <label key={s.code} className="source-item">
                <input type="checkbox" checked={form.sources?.includes(s.code) ?? false} onChange={() => toggleSource(s.code)} />
                <span>
                  <strong>{s.name}</strong>
                  {s.requiresKey && <span className="chip chip-warn">richiede chiave API</span>}
                  <br />
                  <small className="muted">{s.description}</small>
                </span>
              </label>
            ))}
          </div>
        </section>

        <section className="card">
          <div className="card-head">
            <div>
              <h2>Siti da monitorare</h2>
              <p className="muted small">
                Pagine "Lavora con noi" di aziende o portali di settore da cui il robot leggerà gli annunci.
              </p>
            </div>
            <button type="button" className="secondary small" onClick={addSite}>
              + Aggiungi sito
            </button>
          </div>
          {form.sites.length === 0 && <p className="muted small">Nessun sito inserito.</p>}
          {form.sites.map((s) => (
            <div key={s.key} className="site-row">
              <input
                className="site-url"
                value={s.url}
                onChange={(e) => updateSite(s.key, 'url', e.target.value)}
                placeholder="https://www.azienda.it/lavora-con-noi"
                aria-label="URL del sito"
              />
              <input
                className="site-label"
                value={s.label}
                onChange={(e) => updateSite(s.key, 'label', e.target.value)}
                placeholder="Etichetta (facoltativa)"
                maxLength={100}
                aria-label="Etichetta del sito"
              />
              <label className="checkbox small">
                <input type="checkbox" checked={s.enabled} onChange={(e) => updateSite(s.key, 'enabled', e.target.checked)} />
                Attivo
              </label>
              <span className={`site-status ${s.lastStatus ? s.lastStatus.toLowerCase() : ''}`} title={s.lastError ?? ''}>
                {s.lastStatus === 'OK' ? 'Letto' : s.lastStatus === 'ERROR' ? 'Errore' : 'Mai letto'}
              </span>
              <button type="button" className="link-button danger-text" onClick={() => removeSite(s.key)}>
                Rimuovi
              </button>
            </div>
          ))}
        </section>

        <section className="card">
          <h2>Pianificazione</h2>
          <div className="grid-3">
            <div className="field">
              <label htmlFor="frequency">Frequenza di esecuzione</label>
              <select id="frequency" value={form.frequency} onChange={set('frequency')}>
                {Object.entries(FREQUENCIES).map(([v, l]) => (
                  <option key={v} value={v}>
                    {l}
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <span className="label">Stato</span>
              <label className="checkbox">
                <input type="checkbox" checked={form.active} onChange={set('active')} />
                Robot attivo
              </label>
            </div>
          </div>
        </section>

        <div className="form-actions">
          <Link to="/robots" className="button secondary">
            Annulla
          </Link>
          <button type="submit" className="primary" disabled={saving}>
            {saving ? 'Salvataggio…' : isNew ? 'Crea robot' : 'Salva modifiche'}
          </button>
        </div>
      </form>
    </>
  );
}
