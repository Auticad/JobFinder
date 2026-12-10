package com.jobfinder.ranking;

import com.jobfinder.common.ApiException;
import com.jobfinder.robot.ContractType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pesi e preferenze della classifica, uno stato per utente (senza riga valgono i valori predefiniti). */
@Service
public class RankingPrefsService {

    private final JdbcTemplate jdbc;

    public RankingPrefsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public RankingPrefs get(long userId) {
        List<RankingPrefs> rows = jdbc.query("""
                SELECT w_skills, w_role, w_location, w_remote, w_contract, w_salary, w_freshness, w_semantic,
                       wanted_contracts, min_salary_year
                FROM ranking_preferences WHERE user_id = ?
                """, (rs, i) -> {
            Map<Criterion, Integer> w = new EnumMap<>(Criterion.class);
            w.put(Criterion.SKILLS, rs.getInt("w_skills"));
            w.put(Criterion.ROLE, rs.getInt("w_role"));
            w.put(Criterion.LOCATION, rs.getInt("w_location"));
            w.put(Criterion.REMOTE, rs.getInt("w_remote"));
            w.put(Criterion.CONTRACT, rs.getInt("w_contract"));
            w.put(Criterion.SALARY, rs.getInt("w_salary"));
            w.put(Criterion.FRESHNESS, rs.getInt("w_freshness"));
            w.put(Criterion.SEMANTIC, rs.getInt("w_semantic"));
            return new RankingPrefs(w, parseContracts(rs.getString("wanted_contracts")), (Integer) rs.getObject("min_salary_year"));
        }, userId);
        return rows.isEmpty() ? RankingPrefs.defaults() : rows.get(0);
    }

    /**
     * Salva i pesi indicati (quelli non indicati restano come sono), i contratti graditi e il minimo annuo.
     * Almeno un criterio deve avere peso maggiore di zero.
     */
    public RankingPrefs save(long userId, Map<String, Integer> weights, List<String> contracts, Integer minSalaryYear) {
        RankingPrefs current = get(userId);
        Map<Criterion, Integer> w = new EnumMap<>(current.weights());
        if (weights != null) {
            for (Map.Entry<String, Integer> e : weights.entrySet()) {
                Criterion c;
                try {
                    c = Criterion.valueOf(e.getKey());
                } catch (IllegalArgumentException ex) {
                    throw ApiException.badRequest("Criterio sconosciuto: " + e.getKey());
                }
                Integer v = e.getValue();
                if (v == null || v < 0 || v > RankingPrefs.MAX_WEIGHT) {
                    throw ApiException.badRequest("Il peso di «" + c.label() + "» deve essere tra 0 e " + RankingPrefs.MAX_WEIGHT);
                }
                w.put(c, v);
            }
        }
        if (w.values().stream().noneMatch(v -> v > 0)) {
            throw ApiException.badRequest("Attiva almeno un criterio (peso maggiore di zero)");
        }
        Set<ContractType> wanted = EnumSet.noneOf(ContractType.class);
        if (contracts != null) {
            for (String c : contracts) {
                try {
                    wanted.add(ContractType.valueOf(c));
                } catch (IllegalArgumentException | NullPointerException ex) {
                    throw ApiException.badRequest("Tipo di contratto non valido: " + c);
                }
            }
        }
        if (minSalaryYear != null && (minSalaryYear < 0 || minSalaryYear > 1_000_000)) {
            throw ApiException.badRequest("Lo stipendio minimo deve essere tra 0 e 1.000.000 euro l'anno");
        }
        Integer min = minSalaryYear == null || minSalaryYear == 0 ? null : minSalaryYear;

        jdbc.update("""
                INSERT INTO ranking_preferences (user_id, w_skills, w_role, w_location, w_remote, w_contract, w_salary,
                                                 w_freshness, w_semantic, wanted_contracts, min_salary_year)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (user_id) DO UPDATE SET w_skills = EXCLUDED.w_skills, w_role = EXCLUDED.w_role,
                    w_location = EXCLUDED.w_location, w_remote = EXCLUDED.w_remote, w_contract = EXCLUDED.w_contract,
                    w_salary = EXCLUDED.w_salary, w_freshness = EXCLUDED.w_freshness,
                    w_semantic = EXCLUDED.w_semantic, wanted_contracts = EXCLUDED.wanted_contracts, min_salary_year = EXCLUDED.min_salary_year,
                    updated_at = NOW()
                """, userId, w.get(Criterion.SKILLS), w.get(Criterion.ROLE), w.get(Criterion.LOCATION),
                w.get(Criterion.REMOTE), w.get(Criterion.CONTRACT), w.get(Criterion.SALARY), w.get(Criterion.FRESHNESS), w.get(Criterion.SEMANTIC),
                join(wanted), min);
        return get(userId);
    }

    private static String join(Set<ContractType> s) {
        List<String> names = new ArrayList<>();
        s.stream().sorted().forEach(c -> names.add(c.name()));
        return String.join(",", names);
    }

    private static Set<ContractType> parseContracts(String raw) {
        Set<ContractType> out = EnumSet.noneOf(ContractType.class);
        if (raw == null || raw.isBlank()) return out;
        for (String part : raw.split(",")) {
            try {
                out.add(ContractType.valueOf(part.strip()));
            } catch (IllegalArgumentException ignored) {
                // valore non più previsto: si ignora
            }
        }
        return out;
    }
}
