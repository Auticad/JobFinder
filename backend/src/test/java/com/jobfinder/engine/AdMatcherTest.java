package com.jobfinder.engine;

import com.jobfinder.engine.connector.AdContract;
import com.jobfinder.engine.connector.FetchedAd;
import com.jobfinder.robot.ContractType;
import com.jobfinder.robot.RemoteOption;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AdMatcherTest {

    private static SearchCriteria criteri(List<String> keywords, RemoteOption remote, ContractType contract) {
        return new SearchCriteria(keywords, List.of("stage"), "IT", Set.of("italia", "italy"),
                Set.of("roma", "lazio"), true, remote, contract);
    }

    private static FetchedAd annuncio(String title, String location, boolean remote, AdContract contract) {
        return new FetchedAd("1", "https://example.org/1", title, "ACME", location, "Sviluppo backend con Spring",
                remote, null, null, contract, "IT", List.of(), null);
    }

    @Test
    void paroleChiaveAParolaIntera() {
        SearchCriteria c = criteri(List.of("java"), RemoteOption.ANY, null);
        assertThat(AdMatcher.matches(c, annuncio("Sviluppatore Java", "Roma", false, null))).isTrue();
        assertThat(AdMatcher.matches(c, annuncio("Sviluppatore JavaScript", "Roma", false, null))).isFalse();
        assertThat(AdMatcher.matches(c, annuncio("Backend developer", "Roma", false, null))).isFalse();
    }

    @Test
    void paroleEscluseNelTitolo() {
        SearchCriteria c = criteri(List.of("java"), RemoteOption.ANY, null);
        assertThat(AdMatcher.matches(c, annuncio("Stage Java", "Roma", false, null))).isFalse();
    }

    @Test
    void localitaERemoto() {
        SearchCriteria c = criteri(List.of("java"), RemoteOption.ANY, null);
        assertThat(AdMatcher.matches(c, annuncio("Java developer", "Milano", false, null))).isFalse();
        assertThat(AdMatcher.matches(c, annuncio("Java developer", "Europe", true, null))).isTrue();
        assertThat(AdMatcher.matches(criteri(List.of("java"), RemoteOption.REMOTE_ONLY, null),
                annuncio("Java developer", "Roma", false, null))).isFalse();
        assertThat(AdMatcher.matches(criteri(List.of("java"), RemoteOption.NO_REMOTE, null),
                annuncio("Java developer", "Roma", true, null))).isFalse();
    }

    @Test
    void contrattoEsclusoSoloSeIncompatibile() {
        SearchCriteria c = criteri(List.of("java"), RemoteOption.ANY, ContractType.PERMANENT);
        assertThat(AdMatcher.matches(c, annuncio("Java developer", "Roma", false, AdContract.FREELANCE))).isFalse();
        assertThat(AdMatcher.matches(c, annuncio("Java developer", "Roma", false, AdContract.FULL_TIME))).isTrue();
        assertThat(AdMatcher.matches(c, annuncio("Java developer", "Roma", false, null))).isTrue();
    }
}
