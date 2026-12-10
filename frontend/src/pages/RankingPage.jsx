import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { rankingApi } from '../api/client.js';
import SemanticPanel from '../components/SemanticPanel.jsx';
import { DEFAULT_WEIGHTS, WEIGHT_LABELS, hasActiveWeight, weightLabel } from '../rankUtils.js';

const REMOTE_LABELS = { ANY: 'indifferente', ONSITE: 'in sede', HYBRID: 'ibrido', REMOTE: 'da remoto' };

export default function RankingPage() {
  const [data, setData] = useState(null);
  const [weights, setWeights] = useState({});
  const [contracts, setContracts] = useState([]);
  const [salary, setSalary] = useState('');
  const [error, setError] = useState('');
  const [msg, setMsg] = useState('');
  const [saving, setSaving] = useState(false);

  function load(d) {
    setData(d);
    setWeights(Object.fromEntries(d.criteria.map((c) => [c.id, c.weight])));
    setContracts(d.wantedContracts);
    setSalary(d.minSalaryYear == null ? '' : String(d.minSalaryYear));
  }

  useEffect(() => {
    rankingApi.settings().then(load).catch((e) => setError(e.message));
  }, []);

  if (error && !data) return <div className="alert" role="alert">{error}</div>;
  if (!data) return <p className="muted">Caricamento…</p>;

  const toggleContract = (id) =>
    setContracts((c) => (c.includes(id) ? c.filter((x) => x !== id) : [...c, id]));

  async function save(e) {
    e.preventDefault();
    setError('');
    setMsg('');
    setSaving(true);
    try {
      const s = salary.trim() === '' ? null : Number(salary);
      load(await rankingApi.save({ weights, wantedContracts: contracts, minSalaryYear: s }));
      setMsg('Criteri salvati. Gli annunci si riordinano al prossimo caricamento.');
    } catch (err) {
      setError(err.message);
    } finally {
      setSaving(false);
    }
  }

  const p = data.profile;
  const canSave = hasActiveWeight(weights) && !saving;

  return (
    <>
      <header className="page-header">
        <div>
          <h1>Classifica delle offerte</h1>
          <p className="muted">
            Scegli quanto conta ogni criterio: ogni annuncio riceve un punteggio da 0 a 100 e ti mostra da cosa deriva. Il calcolo lo fa il
            programma, senza intelligenza artificiale (tranne il criterio facoltativo «Affinità semantica», che parte spento).
          </p>
        </div>
        <div className="header-side">
          <Link className="button primary" to="/?sort=score">
            Vedi gli annunci in classifica
          </Link>
        </div>
      </header>

      <form className="card stack-form" onSubmit={save} noValidate aria-labelledby="rank-title">
        <h2 id="rank-title">Criteri e pesi</h2>
        <p className="small muted">
          Peso 0 = criterio escluso, 5 = massima importanza. Il punteggio è la media dei criteri pesata: un criterio che per un annuncio non si
          può valutare (dato mancante) non conta né a favore né contro, e lo vedi indicato nella spiegazione.
        </p>
        <p className="small muted">
          Competenze, ruoli, zone e preferenza sul remoto si leggono dal tuo{' '}
          <Link to="/candidate">profilo</Link>: ora hai {p.skills} {p.skills === 1 ? 'competenza' : 'competenze'}
          {p.roles.length > 0 ? `, ruoli: ${p.roles.join(', ')}` : ', nessun ruolo'}
          {p.locations.length > 0 ? `, zone: ${p.locations.join(', ')}` : ', nessuna zona'}, remoto: {REMOTE_LABELS[p.remotePreference] ?? p.remotePreference}.
        </p>

        {msg && <div className="notice" role="status">{msg}</div>}
        {error && <div className="alert" role="alert">{error}</div>}

        <ul className="weight-list">
          {data.criteria.map((c) => (
            <li key={c.id} className="weight-row">
              <div className="weight-head">
                <label htmlFor={`w-${c.id}`}>{c.label}</label>
                <select
                  id={`w-${c.id}`}
                  value={weights[c.id]}
                  onChange={(e) => setWeights((w) => ({ ...w, [c.id]: Number(e.target.value) }))}
                  disabled={saving}
                >
                  {WEIGHT_LABELS.map((l, i) => (
                    <option key={i} value={i}>
                      {i} · {l}
                    </option>
                  ))}
                </select>
              </div>
              <p className="small muted">{c.description}</p>
              {c.id === 'CONTRACT' && (
                <fieldset className="contract-options" disabled={saving}>
                  <legend className="small">Contratti graditi</legend>
                  {data.contractOptions.map((o) => (
                    <label key={o.id} className="checkbox small">
                      <input type="checkbox" checked={contracts.includes(o.id)} onChange={() => toggleContract(o.id)} /> {o.label}
                    </label>
                  ))}
                </fieldset>
              )}
              {c.id === 'SALARY' && (
                <div className="salary-field">
                  <label htmlFor="min-salary" className="small">
                    Stipendio minimo annuo (€)
                  </label>
                  <input
                    id="min-salary"
                    type="number"
                    min="0"
                    max="1000000"
                    step="500"
                    value={salary}
                    onChange={(e) => setSalary(e.target.value)}
                    disabled={saving}
                    placeholder="Es. 30000"
                  />
                  <p className="field-hint">Lordo o netto è a tua scelta: l'annuncio di solito non lo dice, quindi il confronto è indicativo.</p>
                </div>
              )}
              {weights[c.id] > 0 && !c.ready && (
                <p className="small weight-warn">Per ora non entra nel calcolo: {c.note}</p>
              )}
            </li>
          ))}
        </ul>

        {!hasActiveWeight(weights) && <div className="alert" role="alert">Attiva almeno un criterio (peso maggiore di zero).</div>}

        <div className="actions">
          <button type="submit" className="primary" disabled={!canSave}>
            {saving ? 'Salvataggio…' : 'Salva i criteri'}
          </button>
          <button type="button" className="secondary" disabled={saving} onClick={() => setWeights({ ...DEFAULT_WEIGHTS })}>
            Ripristina i pesi predefiniti
          </button>
        </div>
      </form>

      <SemanticPanel onChanged={() => rankingApi.settings().then(setData).catch((e) => setError(e.message))} />

      <section className="card">
        <h2>Che cosa significa il punteggio</h2>
        <ul className="plain-list small">
          <li>
            <strong>È uno strumento per ordinare, non un giudizio.</strong> Dice quanto un annuncio assomiglia a ciò che hai chiesto, non
            quanto è un buon lavoro né quante probabilità hai di essere scelto.
          </li>
          <li>
            Il confronto è di forma: le competenze e i ruoli si cercano come parole intere nel titolo e nella descrizione (fino ai primi
            6.000 caratteri). Un sinonimo che non hai scritto nel profilo non si riconosce: aggiungilo come alias alla competenza (esempio: «Power BI | PowerBI»).
          </li>
          <li>
            Stipendio e contratto si leggono dal testo dell'annuncio solo quando sono chiari; nel dubbio il criterio resta «non valutabile».
          </li>
          <li>
            Si classificano al massimo {data.maxAds} annunci per volta (i più recenti tra quelli che rispettano i filtri); se ce ne sono di più, la
            pagina lo dice.
          </li>
        </ul>
      </section>
    </>
  );
}
