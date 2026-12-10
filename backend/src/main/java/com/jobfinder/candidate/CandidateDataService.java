package com.jobfinder.candidate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cancellazione dei dati del candidato e delle risposte dell'IA che ne derivano. */
@Service
public class CandidateDataService {

    private static final Logger log = LoggerFactory.getLogger(CandidateDataService.class);

    private final JdbcTemplate jdbc;

    public CandidateDataService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Le risposte in cache non si possono collegare a un singolo CV: a ogni modifica dei CV si svuota la cache dell'utente. */
    public void clearAiCache(long userId) {
        jdbc.update("DELETE FROM ai_cache WHERE user_id = ?", userId);
    }

    /** Elimina CV, profilo, lettere, valutazioni, punteggi, preferenze della classifica e cache dell'IA dell'utente. L'account e i robot restano. */
    @Transactional
    public void deleteAll(long userId) {
        jdbc.update("DELETE FROM generated_letters WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM cv_evaluations WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM job_ad_scores WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM ranking_preferences WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM profile_embeddings WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM cv_documents WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM candidate_profiles WHERE user_id = ?", userId);
        clearAiCache(userId);
        log.info("Dati del candidato eliminati: utente {}", userId);
    }
}
