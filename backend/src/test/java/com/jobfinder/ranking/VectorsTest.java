package com.jobfinder.ranking;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class VectorsTest {

    @Test
    void ilCosenoDiVettoriUgualiEUnoDiOrtogonaliZeroDiOppostiMenoUno() {
        float[] a = {1, 2, 3};
        assertThat(Vectors.cosine(a, new float[]{2, 4, 6})).isCloseTo(1.0, within(1e-9));
        assertThat(Vectors.cosine(new float[]{1, 0}, new float[]{0, 5})).isCloseTo(0.0, within(1e-9));
        assertThat(Vectors.cosine(a, new float[]{-1, -2, -3})).isCloseTo(-1.0, within(1e-9));
    }

    @Test
    void ilCosenoNonDipendeDallaLunghezzaDeiVettori() {
        assertThat(Vectors.cosine(new float[]{3, 4}, new float[]{4, 3})).isCloseTo(24.0 / 25.0, within(1e-6));
    }

    @Test
    void vettoriNonConfrontabiliDannoNaN() {
        assertThat(Vectors.cosine(new float[]{1, 2}, new float[]{1, 2, 3})).isNaN();
        assertThat(Vectors.cosine(new float[]{0, 0}, new float[]{1, 2})).isNaN();
        assertThat(Vectors.cosine(null, new float[]{1})).isNaN();
        assertThat(Vectors.cosine(new float[0], new float[0])).isNaN();
    }

    @Test
    void ilPercentileContaIValoriInferioriEUnaMetaDeiPari() {
        double[] ref = Vectors.sortedCopy(new double[]{0.4, 0.1, 0.3, 0.2});     // 0.1 0.2 0.3 0.4
        assertThat(Vectors.percentile(0.4, ref)).isCloseTo(0.875, within(1e-9));  // 3 inferiori + metà di sé stesso
        assertThat(Vectors.percentile(0.1, ref)).isCloseTo(0.125, within(1e-9));
        assertThat(Vectors.percentile(0.5, ref)).isEqualTo(1.0);
        assertThat(Vectors.percentile(0.0, ref)).isEqualTo(0.0);
    }

    @Test
    void conTuttiIValoriUgualiIlPercentileEMezzo() {
        double[] ref = {0.3, 0.3, 0.3, 0.3};
        assertThat(Vectors.percentile(0.3, ref)).isCloseTo(0.5, within(1e-9));
    }

    @Test
    void ilPercentileSenzaRiferimentoNonEsiste() {
        assertThat(Vectors.percentile(0.3, new double[0])).isNaN();
    }

    @Test
    void auc() {
        // separazione perfetta
        assertThat(Vectors.auc(new double[]{0.9, 0.8}, new double[]{0.2, 0.1})).isEqualTo(1.0);
        // separazione invertita
        assertThat(Vectors.auc(new double[]{0.1, 0.2}, new double[]{0.8, 0.9})).isEqualTo(0.0);
        // tutto uguale: come tirare a sorte
        assertThat(Vectors.auc(new double[]{0.5, 0.5}, new double[]{0.5, 0.5})).isEqualTo(0.5);
        // 3 coppie vinte su 4
        assertThat(Vectors.auc(new double[]{0.9, 0.3}, new double[]{0.2, 0.5})).isEqualTo(0.75);
        assertThat(Vectors.auc(new double[]{0.9, 0.6}, new double[]{0.2, 0.5})).isEqualTo(1.0);
        // una coppia pari vale metà: (0,5 + 1) / 2
        assertThat(Vectors.auc(new double[]{0.5}, new double[]{0.5, 0.2})).isEqualTo(0.75);
    }

    @Test
    void aucSenzaUnoDeiDueGruppiNonEsiste() {
        assertThat(Vectors.auc(new double[0], new double[]{0.1})).isNull();
        assertThat(Vectors.auc(new double[]{0.1}, new double[0])).isNull();
    }
}
