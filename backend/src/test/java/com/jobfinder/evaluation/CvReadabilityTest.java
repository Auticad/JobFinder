package com.jobfinder.evaluation;

import com.jobfinder.evaluation.CvReadability.Check;
import com.jobfinder.evaluation.CvReadability.FileInfo;
import com.jobfinder.evaluation.CvReadability.Report;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CvReadabilityTest {

    private static final String PDF = "application/pdf";
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private static final String GOOD_CV = """
            Mario Rossi
            mario.rossi@example.com +39 333 1234567

            Esperienza professionale
            Sviluppatore backend, Acme S.r.l., 03/2021 - 11/2024
            Sviluppo di servizi REST in Java con Spring Boot e PostgreSQL; revisione del codice, test automatici, rilasci.
            Analista junior, Beta S.p.A., 2018 - 2021
            Reportistica in SQL e Power BI per la direzione commerciale, con aggiornamento mensile dei cruscotti.

            Formazione
            Laurea in Informatica, Università di Milano, 2018

            Competenze
            Java, SQL, Spring Boot, PostgreSQL, Docker, Git, Power BI, Python, test automatici, metodologie agili.
            """.repeat(2);

    private static Check check(Report r, String id) {
        return r.checks().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void unCvOrdinatoNonHaProblemi() {
        Report r = CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), GOOD_CV);
        assertThat(r.fail()).isZero();
        assertThat(r.warn()).isZero();
        assertThat(r.ok()).isEqualTo(r.checks().size());
    }

    @Test
    void senzaEmailEUnProblemaGrave() {
        Report r = CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), GOOD_CV.replace("mario.rossi@example.com", ""));
        assertThat(check(r, "email").status()).isEqualTo(CvReadability.FAIL);
        assertThat(check(r, "email").advice()).contains("testo normale");
    }

    @Test
    void senzaTelefonoEUnAvviso() {
        Report r = CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), GOOD_CV.replace("+39 333 1234567", ""));
        assertThat(check(r, "phone").status()).isEqualTo(CvReadability.WARN);
    }

    @Test
    void caratteriDecorativiOIllegibiliSiSegnalanoConLaQuantita() {
        String bad = GOOD_CV + " punto elenco\n".repeat(30);
        Check c = check(CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), bad), "garbled");
        assertThat(c.status()).isEqualTo(CvReadability.FAIL);
        assertThat(c.evidence()).contains("30");

        String few = GOOD_CV + "�";
        assertThat(check(CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), few), "garbled").status())
                .isEqualTo(CvReadability.WARN);
    }

    @Test
    void leLettereSpaziateSiRiconoscono() {
        String spaced = GOOD_CV + "\nE S P E R I E N Z A   L A V O R A T I V A\nF O R M A Z I O N E   A C C A D E M I C A\nC O M P E T E N Z E   T E C N I C H E\n";
        Check c = check(CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), spaced), "spaced");
        assertThat(c.status()).isEqualTo(CvReadability.WARN);
        assertThat(c.evidence()).contains("E S P E R I E N Z A");
    }

    @Test
    void pocoTestoPerPaginaOInAssoluto() {
        Check few = check(CvReadability.analyze(new FileInfo("cv.pdf", PDF, 1000, 1), "Mario Rossi\nSviluppatore Java"), "text");
        assertThat(few.status()).isEqualTo(CvReadability.WARN);
        assertThat(few.evidence()).contains("caratteri");

        // molte pagine ma poco testo: forse sono immagini
        Check perPage = check(CvReadability.analyze(new FileInfo("cv.pdf", PDF, 1000, 8), GOOD_CV.repeat(2).substring(0, 1500)), "text");
        assertThat(perPage.status()).isEqualTo(CvReadability.WARN);
        assertThat(perPage.evidence()).contains("8 pagine");
    }

    @Test
    void leDateNonSiScambianoPerUnTelefono() {
        String onlyDates = GOOD_CV.replace("+39 333 1234567", "").replace("mario.rossi@example.com", "mario.rossi@example.com");
        assertThat(check(CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), onlyDates), "phone").status())
                .isEqualTo(CvReadability.WARN);
        String withNumber = onlyDates + "\nTel. 02 1234 5678\n";
        assertThat(check(CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), withNumber), "phone").status())
                .isEqualTo(CvReadability.OK);
    }

    @Test
    void ilPesoPiccoloSiMostraInKilobyte() {
        Check c = check(CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2), GOOD_CV), "size");
        assertThat(c.evidence()).isEqualTo("Il file pesa 117 KB.");
    }

    @Test
    void paginePesoELunghezza() {
        Report r = CvReadability.analyze(new FileInfo("cv.pdf", PDF, 4 * 1024 * 1024, 5), GOOD_CV);
        assertThat(check(r, "size").status()).isEqualTo(CvReadability.WARN);
        assertThat(check(r, "size").evidence()).contains("4,0 MB");
        assertThat(check(r, "pages").status()).isEqualTo(CvReadability.WARN);
        assertThat(check(r, "pages").evidence()).contains("5 pagine");
    }

    @Test
    void perIlDocxLePagineNonSiGiudicano() {
        Report r = CvReadability.analyze(new FileInfo("cv.docx", DOCX, 50_000, null), GOOD_CV);
        assertThat(check(r, "pages").status()).isEqualTo(CvReadability.OK);
        assertThat(check(r, "pages").evidence()).contains("Word");
        assertThat(check(r, "format").evidence()).contains("DOCX");
    }

    @Test
    void sezioniMancantiEDateMancanti() {
        Report r = CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2),
                "Mario Rossi mario@example.com 333 1234567\nHo lavorato come sviluppatore in diverse aziende e conosco molte tecnologie moderne. ".repeat(20));
        Check s = check(r, "sections");
        assertThat(s.status()).isEqualTo(CvReadability.WARN);
        assertThat(s.evidence()).contains("Esperienza").contains("Formazione").contains("Competenze");
        assertThat(check(r, "dates").status()).isEqualTo(CvReadability.WARN);
    }

    @Test
    void iTitoliDelleSezioniSiRiconosconoAncheInInglese() {
        Report r = CvReadability.analyze(new FileInfo("cv.pdf", PDF, 120_000, 2),
                "Work Experience\n2020 - 2023 Developer\nEducation\n2019 BSc\nSkills\nJava\n" + "x".repeat(900));
        assertThat(check(r, "sections").status()).isEqualTo(CvReadability.OK);
    }

    @Test
    void ilTestoNulloNonFaCrollare() {
        Report r = CvReadability.analyze(new FileInfo("cv.pdf", PDF, 1000, null), null);
        assertThat(r.checks()).isNotEmpty();
        assertThat(check(r, "email").status()).isEqualTo(CvReadability.FAIL);
    }
}
