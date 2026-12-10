package com.jobfinder.ai;

/** Risposta restituita ai servizi del portale; {@code cached} indica che non è partita nessuna chiamata. */
public record AiResult(String text, boolean cached, String provider, String model) {}
