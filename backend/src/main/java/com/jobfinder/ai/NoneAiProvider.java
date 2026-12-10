package com.jobfinder.ai;

import com.jobfinder.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Provider predefinito: nessuna funzione con IA. Il resto del portale funziona senza. */
@Component
public class NoneAiProvider implements AiProvider {

    @Override
    public String id() { return "none"; }

    @Override
    public boolean available() { return false; }

    @Override
    public boolean external() { return false; }

    @Override
    public String model() { return ""; }

    @Override
    public AiCompletion complete(AiPrompt prompt, int maxOutputTokens) {
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, unavailableReason());
    }
}
