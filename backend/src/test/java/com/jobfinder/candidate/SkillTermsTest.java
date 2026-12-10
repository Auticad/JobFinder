package com.jobfinder.candidate;

import com.jobfinder.common.ApiException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SkillTermsTest {

    @Test
    void nomeEAliasSiSeparanoDalBarraVerticale() {
        String item = "Power BI | PowerBI |  Microsoft Power BI ";
        assertThat(SkillTerms.name(item)).isEqualTo("Power BI");
        assertThat(SkillTerms.aliases(item)).containsExactly("PowerBI", "Microsoft Power BI");
        assertThat(SkillTerms.all(item)).containsExactly("Power BI", "PowerBI", "Microsoft Power BI");
    }

    @Test
    void unaCompetenzaSenzaAliasEUnaSolaForma() {
        assertThat(SkillTerms.name("Java")).isEqualTo("Java");
        assertThat(SkillTerms.aliases("Java")).isEmpty();
        assertThat(SkillTerms.all("Java")).containsExactly("Java");
        assertThat(SkillTerms.name(null)).isEmpty();
        assertThat(SkillTerms.all("  |  ")).isEmpty();
    }

    @Test
    void alleAnalisiEsterneVannoSoloINomi() {
        List<String> skills = List.of("Power BI | PowerBI", "SQL", "Java | JDK | J2EE");
        assertThat(SkillTerms.names(skills)).containsExactly("Power BI", "SQL", "Java");
        assertThat(SkillTerms.allTerms(skills)).containsExactly("Power BI", "PowerBI", "SQL", "Java", "JDK", "J2EE");
    }

    // ---------- pulizia delle voci salvate ----------

    @Test
    void leVociSiPulisconoSenzaDoppioni() {
        List<String> out = CandidateProfileService.skillItems(List.of(
                "  Java |JDK| jdk |  J2EE ", "java", "Spring Boot", "C++, C#", "", "  |  ", "SQL | "));
        assertThat(out).containsExactly("Java | JDK | J2EE", "Spring Boot", "C++ C#", "SQL");   // «java» è lo stesso nome; vuoti e virgole tolti
    }

    @Test
    void ilNomeUgualeAdUnAliasNonSiRipete() {
        assertThat(CandidateProfileService.skillItems(List.of("Java | java | JAVA"))).containsExactly("Java");
    }

    @Test
    void ognunaDelleFormePuAvereAlMassimoSessantaCaratteri() {
        assertThat(CandidateProfileService.skillItems(List.of("a".repeat(60) + " | " + "b".repeat(60)))).hasSize(1);
        assertThatThrownBy(() -> CandidateProfileService.skillItems(List.of("Java | " + "x".repeat(61))))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void alMassimoSeiAliasPerCompetenza() {
        assertThat(CandidateProfileService.skillItems(List.of("A | b | c | d | e | f | g"))).hasSize(1);   // nome + 6 alias
        assertThatThrownBy(() -> CandidateProfileService.skillItems(List.of("A | b | c | d | e | f | g | h")))
                .isInstanceOf(ApiException.class).hasMessageContaining("alias");
    }

    @Test
    void ilLimiteDiQuarantaVociValeSulleCompetenzeNonSugliAlias() {
        List<String> forty = java.util.stream.IntStream.range(0, 40).mapToObj(i -> "voce" + i + " | alias" + i).toList();
        assertThat(CandidateProfileService.skillItems(forty)).hasSize(40);
        List<String> fortyOne = java.util.stream.IntStream.range(0, 41).mapToObj(i -> "voce" + i).toList();
        assertThatThrownBy(() -> CandidateProfileService.skillItems(fortyOne)).isInstanceOf(ApiException.class);
    }
}
