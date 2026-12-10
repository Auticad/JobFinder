package com.jobfinder.ai;

/** Testo di terzi (annuncio, CV) passato al modello come dato da analizzare, mai come istruzione. */
public record AiDocument(String label, String text) {}
