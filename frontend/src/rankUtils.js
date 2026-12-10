/** Testi e piccole funzioni della classifica delle offerte (Fase 6). */

/** Pesi di partenza: gli stessi del server (servono solo al pulsante "Ripristina pesi predefiniti"). */
export const DEFAULT_WEIGHTS = { SKILLS: 5, ROLE: 4, LOCATION: 3, REMOTE: 3, CONTRACT: 2, SALARY: 2, FRESHNESS: 1, SEMANTIC: 0 };

export const WEIGHT_LABELS = ['Escluso', 'Poco importante', 'Abbastanza', 'Importante', 'Molto importante', 'Fondamentale'];

export function weightLabel(w) {
  return WEIGHT_LABELS[w] ?? String(w);
}

/** Classe di colore del punteggio: alto, medio, basso; "none" se non calcolabile. */
export function scoreTone(score) {
  if (score == null) return 'none';
  if (score >= 70) return 'high';
  if (score >= 40) return 'mid';
  return 'low';
}

/** "Calcolato su 3 criteri attivi su 5": quanto dato c'è dietro il numero. */
export function scoreBasis(score) {
  if (!score) return '';
  if (score.score == null) return 'Nessun criterio attivo si può valutare per questo annuncio.';
  if (score.evaluated === score.active) {
    return score.active === 1 ? 'Calcolato su 1 criterio.' : `Calcolato su tutti i ${score.active} criteri attivi.`;
  }
  return `Calcolato su ${score.evaluated} dei ${score.active} criteri attivi: gli altri non sono valutabili per questo annuncio e non contano.`;
}

/** "+12,3" (punti che il criterio aggiunge al totale), con la virgola decimale. */
export function formatPoints(points) {
  if (points == null) return '–';
  return `+${points.toLocaleString('it-IT', { minimumFractionDigits: 1, maximumFractionDigits: 1 })}`;
}

/** Avviso quando ci sono più annunci di quelli che si classificano. */
export function notRankedLine(page) {
  if (!page || !page.notRanked) return '';
  return `Classificati i ${page.totalItems} annunci più recenti: altri ${page.notRanked} non sono stati classificati. Restringi la ricerca con i filtri per includerli.`;
}

/** True se almeno un peso è maggiore di zero (il server rifiuta l'impostazione se sono tutti a zero). */
export function hasActiveWeight(weights) {
  return Object.values(weights).some((w) => Number(w) > 0);
}

/** Costo in dollari di un calcolo, con la precisione che serve a cifre da pochi centesimi. */
export function formatCost(usd) {
  if (usd == null) return '–';
  if (usd === 0) return '0 $';
  if (usd < 0.001) return 'meno di 0,001 $';
  return `${usd.toLocaleString('it-IT', { minimumFractionDigits: 3, maximumFractionDigits: 3 })} $`;
}

/** L'AUC come numero italiano a due decimali: "0,73". */
export function formatAuc(auc) {
  if (auc == null) return '–';
  return auc.toLocaleString('it-IT', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

/**
 * Lettura indicativa dell'AUC (0,5 = come tirare a sorte, 1 = separazione perfetta). Le soglie sono
 * una regola pratica, non uno standard: con pochi casi l'AUC oscilla molto.
 */
export function aucVerdict(auc) {
  if (auc == null) return 'non calcolabile';
  if (auc < 0.55) return 'quasi come tirare a sorte';
  if (auc < 0.65) return 'separazione debole';
  if (auc < 0.75) return 'separazione discreta';
  return 'separazione buona';
}

/** "12 annunci su 40 hanno l'affinità calcolata": stato dell'avanzamento. */
export function semanticProgress(status) {
  if (!status) return '';
  if (status.adsTotal === 0) return 'Non ci sono annunci da confrontare.';
  if (status.adsPending === 0) return `Tutti i ${status.adsTotal} annunci hanno l'affinità calcolata.`;
  return `${status.adsReady} annunci su ${status.adsTotal} hanno l'affinità calcolata; ne mancano ${status.adsPending}.`;
}

/** Quanti giri di calcolo servono ancora per finire (ogni giro ha un tetto di annunci). */
export function roundsLeft(pending, maxPerRefresh) {
  if (!pending || pending <= 0 || !maxPerRefresh) return 0;
  return Math.ceil(pending / maxPerRefresh);
}
