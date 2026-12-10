package com.jobfinder.ranking;

import java.util.Arrays;

/** Calcoli sui vettori degli embeddings: coseno e posizione in una distribuzione. */
final class Vectors {

    private Vectors() {}

    /** Coseno tra due vettori; NaN se le dimensioni non coincidono o un vettore è nullo (non confrontabili). */
    static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return Double.NaN;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            na += (double) a[i] * a[i];
            nb += (double) b[i] * b[i];
        }
        if (na == 0 || nb == 0) return Double.NaN;
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    /** Quota (0-1) dei valori di riferimento inferiori a x; a parità metà. {@code sorted} deve essere ordinato in modo crescente. */
    static double percentile(double x, double[] sorted) {
        if (sorted.length == 0) return Double.NaN;
        int lo = lowerBound(sorted, x);
        int hi = upperBound(sorted, x);
        return (lo + 0.5 * (hi - lo)) / sorted.length;
    }

    static double[] sortedCopy(double[] values) {
        double[] c = Arrays.copyOf(values, values.length);
        Arrays.sort(c);
        return c;
    }

    private static int lowerBound(double[] a, double x) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] < x) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    private static int upperBound(double[] a, double x) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] <= x) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    /**
     * Area sotto la curva ROC: probabilità che un caso positivo abbia un valore maggiore di uno negativo (a parità metà).
     * 0,5 = come tirare a sorte, 1 = separazione perfetta. Null se manca uno dei due gruppi.
     */
    static Double auc(double[] positives, double[] negatives) {
        if (positives.length == 0 || negatives.length == 0) return null;
        double wins = 0;
        for (double p : positives) {
            for (double n : negatives) {
                if (p > n) wins += 1;
                else if (p == n) wins += 0.5;
            }
        }
        return wins / ((double) positives.length * negatives.length);
    }
}
