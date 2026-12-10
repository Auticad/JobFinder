package com.jobfinder.candidate;

import com.jobfinder.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CvTextExtractorTest {

    private final CvTextExtractor extractor = new CvTextExtractor();

    private void assertRejected(byte[] data, String messagePart) {
        assertThatThrownBy(() -> extractor.extract(data))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(e.getMessage()).containsIgnoringCase(messagePart);
                });
    }

    // ---------- riconoscimento del formato ----------

    @Test
    void ilFormatoSiRiconoscePerIlContenutoNonPerLEstensione() throws Exception {
        assertThat(CvTextExtractor.detect(CvFixtures.cvPdf("Mario Rossi"))).isEqualTo(CvTextExtractor.Kind.PDF);
        assertThat(CvTextExtractor.detect(CvFixtures.cvDocx("Mario Rossi"))).isEqualTo(CvTextExtractor.Kind.DOCX);
        assertThat(CvTextExtractor.detect("Questo è solo testo semplice, non un documento".getBytes(StandardCharsets.UTF_8))).isNull();
        assertThat(CvTextExtractor.detect(new byte[]{1, 2, 3})).isNull();
        assertThat(CvTextExtractor.detect("MZ eseguibile".getBytes(StandardCharsets.UTF_8))).isNull();
    }

    @Test
    void unFileNonSupportatoVieneRifiutato() {
        assertRejected("%non e un pdf, solo testo lungo abbastanza per essere un file qualunque".getBytes(StandardCharsets.UTF_8), "non supportato");
    }

    // ---------- PDF ----------

    @Test
    void sileggeIlTestoDiUnPdf() throws Exception {
        CvTextExtractor.Extracted e = extractor.extract(CvFixtures.cvPdf("Mario Rossi"));
        assertThat(e.kind()).isEqualTo(CvTextExtractor.Kind.PDF);
        assertThat(e.text()).contains("Mario Rossi").contains("Spring Boot").contains("Competenze: Java, SQL, Docker, React");
        assertThat(e.pages()).isEqualTo(1);
        assertThat(e.truncated()).isFalse();
    }

    @Test
    void unPdfSenzaTestoEUnaScansioneEVieneRifiutato() throws Exception {
        assertRejected(CvFixtures.pdf(1), "scansione");
    }

    @Test
    void unPdfConTroppePagineVieneRifiutato() throws Exception {
        assertRejected(CvFixtures.pdf(CvTextExtractor.MAX_PAGES + 1, "Mario Rossi sviluppatore con molta esperienza professionale"), "pagine");
    }

    @Test
    void unPdfDanneggiatoVieneRifiutatoSenzaErroriInterni() throws Exception {
        byte[] ok = CvFixtures.cvPdf("Mario Rossi");
        byte[] broken = java.util.Arrays.copyOf(ok, ok.length / 3);
        assertRejected(broken, "pdf");
        assertRejected("%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\nnon e un pdf vero, solo l'intestazione".getBytes(StandardCharsets.UTF_8), "pdf");
    }

    // ---------- DOCX ----------

    @Test
    void sileggeIlTestoDiUnDocxConTabulazioniIntestazioneEDoppioni() throws Exception {
        String body = CvFixtures.paragraph("Mario Rossi")
                + "<w:p><w:r><w:t>Java</w:t><w:tab/><w:t>Spring Boot</w:t></w:r></w:p>"
                + CvFixtures.paragraph("Sviluppatore con esperienza in progetti web e database relazionali")
                // la stessa casella di testo compare due volte (Choice e Fallback): si legge una volta sola
                + "<mc:AlternateContent xmlns:mc=\"http://schemas.openxmlformats.org/markup-compatibility/2006\">"
                + "<mc:Choice>" + CvFixtures.paragraph("Casella unica") + "</mc:Choice>"
                + "<mc:Fallback>" + CvFixtures.paragraph("Casella unica") + "</mc:Fallback></mc:AlternateContent>"
                + "<w:p><w:del><w:r><w:delText>testo cancellato</w:delText></w:r></w:del></w:p>";
        byte[] file = CvFixtures.docx(body, CvFixtures.paragraph("mario.rossi@example.com"));
        CvTextExtractor.Extracted e = extractor.extract(file);
        assertThat(e.kind()).isEqualTo(CvTextExtractor.Kind.DOCX);
        assertThat(e.text()).startsWith("mario.rossi@example.com");   // l'intestazione ha i contatti
        assertThat(e.text()).contains("Mario Rossi").contains("Java Spring Boot");
        assertThat(e.text().split("Casella unica", -1)).hasSize(2);
        assertThat(e.text()).doesNotContain("cancellato");
    }

    @Test
    void unDocxConMacroVieneRifiutato() throws Exception {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("word/document.xml", ("<w:document " + CvFixtures.W + "><w:body>" + CvFixtures.paragraph("x".repeat(80)) + "</w:body></w:document>").getBytes(StandardCharsets.UTF_8));
        parts.put("word/vbaProject.bin", new byte[]{1, 2, 3});
        assertRejected(CvFixtures.zip(parts), "macro");
    }

    @Test
    void unaZipBombVieneRifiutata() throws Exception {
        // 30 MB di zeri si comprimono in pochi KB: il limite è sulla dimensione scompattata
        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("word/document.xml", ("<w:document " + CvFixtures.W + "><w:body><w:p><w:r><w:t>" + "a".repeat(30 * 1024 * 1024)
                + "</w:t></w:r></w:p></w:body></w:document>").getBytes(StandardCharsets.UTF_8));
        byte[] bomb = CvFixtures.zip(parts);
        assertThat(bomb.length).isLessThan(200_000);
        assertRejected(bomb, "troppo grande");
    }

    @Test
    void unaZipConMoltiFileDiServizioVieneRifiutata() throws Exception {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("word/document.xml", ("<w:document " + CvFixtures.W + "><w:body>" + CvFixtures.paragraph("x".repeat(80)) + "</w:body></w:document>").getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < CvTextExtractor.MAX_DOCX_ENTRIES + 5; i++) parts.put("junk/" + i + ".txt", new byte[]{1});
        assertRejected(CvFixtures.zip(parts), "troppi elementi");
    }

    @Test
    void unaZipSenzaDocumentoWordVieneRifiutata() throws Exception {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("altro.txt", "ciao".getBytes(StandardCharsets.UTF_8));
        assertRejected(CvFixtures.zip(parts), "word valido");
    }

    @Test
    void leEntitaEsterneXmlNonVengonoRisolte() throws Exception {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<w:document " + CvFixtures.W + "><w:body><w:p><w:r><w:t>&x;</w:t></w:r></w:p><w:p><w:r><w:t>"
                + "Testo normale abbastanza lungo da superare la soglia minima di caratteri</w:t></w:r></w:p></w:body></w:document>";
        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("word/document.xml", xxe.getBytes(StandardCharsets.UTF_8));
        byte[] file = CvFixtures.zip(parts);
        try {
            assertThat(extractor.extract(file).text()).doesNotContain("root:");
        } catch (ApiException e) {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        }
    }

    @Test
    void ilTestoVieneTroncatoAlLimite() throws Exception {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 1500; i++) body.append(CvFixtures.paragraph("Riga numero " + i + " " + "parola ".repeat(8)));
        CvTextExtractor.Extracted e = extractor.extract(CvFixtures.docx(body.toString()));
        assertThat(e.truncated()).isTrue();
        assertThat(e.text().length()).isEqualTo(CvTextExtractor.MAX_TEXT_CHARS);
    }

    // ---------- pulizia del testo ----------

    @Test
    void ilTestoNonHaCaratteriInvisibiliNeDiControllo() {
        String dirty = "Ma\u200Brio\u202E Ros\u0000si\u00A0Java\r\n\r\n\r\n\r\nSecond\u0007a riga   con   spazi";
        String clean = TextCleaner.document(dirty);
        assertThat(clean).isEqualTo("Mario Rossi Java\n\nSeconda riga con spazi");
    }

    @Test
    void ilNomeDelFileSiRipulisce() {
        var pdf = CvTextExtractor.Kind.PDF;
        var docx = CvTextExtractor.Kind.DOCX;
        assertThat(CvService.safeName("../../etc/passwd.pdf", pdf)).isEqualTo("passwd.pdf");
        assertThat(CvService.safeName("C:\\Users\\mario\\CV Mario Rossi.docx", docx)).isEqualTo("CV Mario Rossi.docx");
        assertThat(CvService.safeName("<script>alert(1)</script>.pdf", pdf)).isEqualTo("script_.pdf");
        assertThat(CvService.safeName("", pdf)).isEqualTo("CV.pdf");
        assertThat(CvService.safeName(null, docx)).isEqualTo("CV.docx");
        assertThat(CvService.safeName("cv.txt", pdf)).isEqualTo("cv.pdf");   // estensione del tipo reale
        assertThat(CvService.safeName("a".repeat(300) + ".pdf", pdf).length()).isLessThanOrEqualTo(104);
    }
}
