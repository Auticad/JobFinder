package com.jobfinder.interview;

import com.jobfinder.evaluation.TermMatcher;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Suggerisce gli argomenti del banco da ripassare leggendo il testo di un annuncio.
 * <p>
 * È un confronto di forma, come per la valutazione del CV: si cercano parole intere (senza distinguere maiuscole né
 * accenti) da una tabella fissa. Non capisce il senso della frase: "rest" può comparire come parola comune, e un
 * annuncio che non nomina una tecnologia non la fa suggerire. Per questo è un suggerimento, non un filtro.
 * Niente IA e nessun dato esce dal portale.
 */
public final class InterviewTopicSuggester {

    /** Un argomento suggerito e i termini dell'annuncio che lo hanno fatto scegliere. */
    public record Suggestion(String topic, List<String> matched) {}

    /** Argomento del banco → termini che lo richiamano. L'ordine di inserimento è l'ordine di parità. */
    static final Map<String, List<String>> TERMS = new LinkedHashMap<>();

    static {
        TERMS.put("java", List.of("java", "jvm", "jdk", "jakarta", "maven", "gradle", "junit"));
        TERMS.put("spring-boot", List.of("spring", "spring boot", "springboot", "spring mvc", "spring security"));
        TERMS.put("javascript", List.of("javascript", "js", "typescript", "ecmascript", "node.js", "nodejs", "node"));
        TERMS.put("react", List.of("react", "react.js", "reactjs", "redux", "next.js", "nextjs"));
        TERMS.put("rest", List.of("rest", "restful", "openapi", "swagger", "web services", "microservizi", "microservices"));
        TERMS.put("db-app", List.of("sql", "postgresql", "postgres", "mysql", "mariadb", "oracle", "database", "jdbc",
                "jpa", "hibernate", "orm", "mongodb", "sql server"));
        TERMS.put("docker", List.of("docker", "container", "containers", "kubernetes", "k8s", "devops", "ci/cd"));
        TERMS.put("spring-ai", List.of("spring ai", "llm", "llms", "genai", "generative ai", "openai", "langchain",
                "prompt engineering", "chatbot"));
        TERMS.put("rag", List.of("rag", "retrieval", "vector database", "vettoriale", "knowledge base"));
        TERMS.put("embedding", List.of("embedding", "embeddings", "pgvector", "qdrant", "semantic search", "ricerca semantica"));
    }

    private InterviewTopicSuggester() {}

    /** Argomenti tecnici citati nel testo, dal più richiamato al meno; vuoto se il testo non ne nomina nessuno. */
    public static List<Suggestion> suggest(String text) {
        TermMatcher matcher = new TermMatcher(text);
        List<Suggestion> found = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : TERMS.entrySet()) {
            List<String> matched = new ArrayList<>();
            for (String term : e.getValue()) {
                if (matcher.find(term).isPresent()) matched.add(term);
            }
            if (!matched.isEmpty()) found.add(new Suggestion(e.getKey(), List.copyOf(matched)));
        }
        // ordinamento stabile: a parità di termini trovati resta l'ordine della tabella
        found.sort(Comparator.comparingInt((Suggestion s) -> s.matched().size()).reversed());
        return found;
    }
}
