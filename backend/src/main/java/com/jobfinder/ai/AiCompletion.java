package com.jobfinder.ai;

/** Risposta grezza del provider con i token usati. */
public record AiCompletion(String text, String model, int inputTokens, int outputTokens) {}
