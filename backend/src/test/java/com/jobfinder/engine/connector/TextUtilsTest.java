package com.jobfinder.engine.connector;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextUtilsTest {

    @Test
    void convertePulisceENormalizza() {
        assertThat(TextUtils.htmlToText("<p>Sviluppatore <b>Java</b>&nbsp;Senior</p>")).isEqualTo("Sviluppatore Java Senior");
        assertThat(TextUtils.htmlToText(null)).isEmpty();
        assertThat(TextUtils.normalize("Città  di FORLÌ")).contains("citta").contains("forli");
    }

    @Test
    void tagliaGliEstrattiAFineParola() {
        String text = "uno due tre quattro cinque sei sette otto";
        String ex = TextUtils.excerpt(text, 20);
        assertThat(ex).endsWith("…");
        assertThat(ex.length()).isLessThanOrEqualTo(21);
        assertThat(ex).doesNotContain("quat…");
        assertThat(TextUtils.excerpt("corto", 20)).isEqualTo("corto");
    }

    @Test
    void riconosceIlLavoroDaRemoto() {
        assertThat(TextUtils.looksRemote("Java developer - full remote")).isTrue();
        assertThat(TextUtils.looksRemote("Magazziniere a Roma")).isFalse();
    }
}
