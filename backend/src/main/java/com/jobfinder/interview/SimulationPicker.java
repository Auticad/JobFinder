package com.jobfinder.interview;

import com.jobfinder.interview.QuestionBank.Question;

import java.util.*;

/**
 * Sceglie le domande di una simulazione di colloquio. È una funzione pura (nessun accesso a rete o database):
 * le domande sono distribuite tra gli argomenti, nell'ordine di un colloquio vero (prima HR, poi tecniche).
 */
final class SimulationPicker {

    static final int MIN_QUESTIONS = 3;
    static final int DEFAULT_COUNT = 6;
    static final int MAX_COUNT = 10;

    private SimulationPicker() {}

    /**
     * @param kind       tech, hr o mixed
     * @param skipKnown  se vero si preferiscono le domande non segnate «Sapevo» (le altre servono solo a completare)
     */
    static List<Question> pick(QuestionBank bank, String kind, Collection<String> topics, int level, int count,
                               boolean skipKnown, Set<String> known, Random random) {
        List<Question> tech = "hr".equals(kind) ? List.of() : filter(bank.find("tech", null, level == 0 ? null : level), topics);
        List<Question> hr = "tech".equals(kind) ? List.of() : bank.find("hr", null, level == 0 ? null : level);

        int total = Math.min(count, tech.size() + hr.size());
        int hrWanted = switch (kind) {
            case "hr" -> total;
            case "tech" -> 0;
            default -> hr.isEmpty() ? 0 : Math.max(1, Math.round(total / 3f));
        };
        hrWanted = Math.min(hrWanted, hr.size());
        int techWanted = Math.min(total - hrWanted, tech.size());
        hrWanted = Math.min(hr.size(), total - techWanted);   // se le tecniche non bastano, si completa con HR

        List<Question> out = new ArrayList<>(spread(hr, hrWanted, skipKnown, known, random));
        out.addAll(spread(tech, techWanted, skipKnown, known, random));
        return out;
    }

    private static List<Question> filter(List<Question> list, Collection<String> topics) {
        if (topics == null || topics.isEmpty()) return list;
        return list.stream().filter(q -> topics.contains(q.topic())).toList();
    }

    /** Prende {@code n} domande girando tra gli argomenti, in ordine casuale dentro ciascuno. */
    static List<Question> spread(List<Question> pool, int n, boolean skipKnown, Set<String> known, Random random) {
        if (n <= 0 || pool.isEmpty()) return List.of();
        List<Question> preferred = new ArrayList<>();
        List<Question> rest = new ArrayList<>();
        for (Question q : pool) {
            if (skipKnown && known.contains(q.id())) rest.add(q);
            else preferred.add(q);
        }
        List<Question> out = new ArrayList<>(roundRobin(preferred, n, random));
        if (out.size() < n) out.addAll(roundRobin(rest, n - out.size(), random));
        return out;
    }

    private static List<Question> roundRobin(List<Question> pool, int n, Random random) {
        Map<String, List<Question>> byTopic = new LinkedHashMap<>();
        for (Question q : pool) byTopic.computeIfAbsent(q.topic(), k -> new ArrayList<>()).add(q);
        List<List<Question>> groups = new ArrayList<>(byTopic.values());
        groups.forEach(g -> Collections.shuffle(g, random));
        Collections.shuffle(groups, random);
        List<Question> out = new ArrayList<>();
        int round = 0;
        while (out.size() < n && !groups.isEmpty()) {
            boolean any = false;
            for (List<Question> g : groups) {
                if (round < g.size() && out.size() < n) {
                    out.add(g.get(round));
                    any = true;
                }
            }
            if (!any) break;
            round++;
        }
        return out;
    }
}
