package com.jobfinder.ai;

import com.jobfinder.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Con il provider "nessuno" (predefinito) o sconosciuto le funzioni con IA restano spente e non toccano il database. */
class AiServiceNoneTest {

    private static final AiRequest REQUEST = new AiRequest("LETTER", "v1", "Istruzioni", List.of(), "Compito", 100);

    @Test
    void senzaProviderLaRichiestaDaServizioNonDisponibile() {
        for (String selected : new String[]{"none", "sconosciuto", ""}) {
            AiService ai = new AiService(List.of(new NoneAiProvider()), null, null, null, selected, 20, 5, 30, 60000);
            assertThatThrownBy(() -> ai.run(1L, REQUEST)).isInstanceOf(ApiException.class)
                    .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        }
    }
}
