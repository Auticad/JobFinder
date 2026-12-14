package com.jobfinder.ads;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class AdDtos {
    private AdDtos() {}

    public record RobotRef(Long id, String name) {}

    public record AdItem(
            Long id, String sourceCode, String sourceName, String title, String company, String location,
            String excerpt, boolean remote, String salaryText, String contractText, String url,
            LocalDateTime publishedAt, LocalDateTime firstFoundAt, boolean isNew, List<RobotRef> robots,
            boolean saved, boolean dismissed, String note, String applicationStatus,
            LocalDateTime appliedAt, LocalDateTime statusChangedAt,
            LocalDateTime interviewAt, LocalDateTime reviewAt) {}

    /**
     * Pagina di risultati. Con l'ordinamento per punteggio, scores contiene la spiegazione di ogni annuncio della
     * pagina (chiave: id dell'annuncio) e notRanked il numero di annunci oltre il limite di quelli classificati.
     */
    public record AdPage(List<AdItem> items, int page, int size, long totalItems, int totalPages,
                         Map<Long, AdScore> scores, long notRanked) {
        public AdPage(List<AdItem> items, int page, int size, long totalItems, int totalPages) {
            this(items, page, size, totalItems, totalPages, null, 0);
        }
    }

    /**
     * Contributo di un criterio al punteggio. value (0-1) e points sono null quando il criterio non si può valutare
     * per questo annuncio: in quel caso evidence ne dà il motivo e il criterio non entra nel calcolo.
     */
    public record ScoreComponent(String criterion, String label, int weight, Double value, Double points, String evidence) {}

    /**
     * Punteggio 0-100 di un annuncio con la spiegazione. score è null se nessun criterio attivo era valutabile;
     * evaluated/active dicono su quanti criteri attivi si basa il punteggio.
     */
    public record AdScore(Integer score, int evaluated, int active, List<ScoreComponent> components, String method) {}

    /**
     * Filtri della ricerca; i campi null non filtrano.
     * state: active (tutti tranne gli scartati, default), new (non visti), saved, applied (con candidatura),
     * dismissed (scartati).
     */
    public record AdSearchQuery(
            String q, Long robotId, String source, Integer days, Boolean remote, String location,
            String state, String sort, int page, int size) {}

    /** Numero di annunci per stato, per le schede in cima alla ricerca. */
    public record AdCounts(long active, long fresh, long saved, long applied, long dismissed) {}

    /**
     * Modifica parziale dello stato: i campi null restano invariati; note, applicationStatus e interviewAt "" cancellano.
     * interviewAt: data e ora del colloquio (ISO, es. 2026-12-20T10:30), ammessa solo per una scheda in Colloquio.
     * stillActive true: l'utente conferma che una candidatura ferma è ancora in corso (azzera il conteggio dei giorni).
     */
    public record AdStatePatch(Boolean seen, Boolean saved, Boolean dismissed, String note, String applicationStatus,
                               String interviewAt, Boolean stillActive) {
        public AdStatePatch(Boolean seen, Boolean saved, Boolean dismissed, String note, String applicationStatus) {
            this(seen, saved, dismissed, note, applicationStatus, null, null);
        }
    }

    public record MarkSeenResult(int updated) {}
}
