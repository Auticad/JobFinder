package com.jobfinder.engine.connector;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LinkedInConnectorTest {

    @Test
    void scriveLaZonaPerEsteso_eRipiegaSuRegioneEPaese() {
        List<LinkedInConnector.Place> places =
                LinkedInConnector.places(new RobotQuery("java", "IT", "Lombardia", "Milano"));
        assertThat(places).extracting(LinkedInConnector.Place::location)
                .containsExactly("Milano, Lombardia, Italia", "Lombardia, Italia", "Italia");
    }

    @Test
    void usaIlGeoIdPerRoma() {
        LinkedInConnector.Place roma = LinkedInConnector.places(new RobotQuery("java", "IT", "Lazio", "Roma")).get(0);
        assertThat(roma.geoId()).isEqualTo("90009956");
    }

    @Test
    void capisceSeLinkedInHaInterpretatoUnAltroPosto() {
        LinkedInConnector.Place viterbo = new LinkedInConnector.Place("Viterbo, Lazio, Italia", null, "Viterbo");
        String ok = "<html><head><title>Offerte di lavoro per Java qui: Viterbo, Lazio, Italia (12 nuove)</title></head></html>";
        String ko = "<html><head><title>Offerte di lavoro per Java qui: Boltiere, Lombardia, Italia (3)</title></head></html>";
        assertThat(LinkedInConnector.placeMatches(viterbo, ok)).isTrue();
        assertThat(LinkedInConnector.placeMatches(viterbo, ko)).isFalse();
        assertThat(LinkedInConnector.placeMatches(viterbo, "<html><head><title>Altro</title></head></html>")).isTrue();
    }
}
