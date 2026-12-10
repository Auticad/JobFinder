package com.jobfinder.ranking;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AliasSuggestionServiceTest {

    @Test
    void ilNomeInUnaParolaEIGruppiNotiSonoCandidati() {
        assertThat(AliasSuggestionService.candidates(List.of("Power BI"))).contains("PowerBI", "Microsoft Power BI");
        assertThat(AliasSuggestionService.candidates(List.of("PostgreSQL"))).containsExactly("Postgres");
        assertThat(AliasSuggestionService.candidates(List.of("JavaScript"))).containsExactly("JS");
    }

    @Test
    void leFormeGiaScritteNonVengonoRipetuteNeConfuseConLeMaiuscole() {
        assertThat(AliasSuggestionService.candidates(List.of("Power BI", "powerbi", "Microsoft Power BI"))).doesNotContain("PowerBI", "Microsoft Power BI");
        assertThat(AliasSuggestionService.candidates(List.of("Postgres"))).contains("PostgreSQL").doesNotContain("Postgres");
    }

    @Test
    void unaCompetenzaSconosciutaSenzaSpaziNonHaCandidati() {
        assertThat(AliasSuggestionService.candidates(List.of("Rust"))).isEmpty();
    }
}
