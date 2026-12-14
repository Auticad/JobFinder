package com.jobfinder.cvtailor;

import com.jobfinder.common.ApiException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Parti pure della fase 15: lettura della risposta del modello, controllo dei numeri, normalizzazione ed esportazione. */
class CvTailorUnitTest {

    private static final String CV = "# Mario Rossi\nmario@example.com\n\n## Esperienza\n- Sviluppatore Java presso Acme (2019-2023)\n- Ho ridotto i tempi del 30%\n\n## Competenze\n- Java, SQL, Docker";

    // ---------- parser ----------

    @Test
    void ilParserLeggeUnaRispostaCompletaAncheConRecintiDiCodiceETestoAttorno() {
        String raw = "Ecco il risultato:\n```json\n" + "{\"cv\": " + quote(CV) + ", \"changes\": [\"Spostato SQL in alto\", \"  \"], \"gaps\": [\"Kubernetes\"]}" + "\n```";
        CvTailorParser.Parsed p = CvTailorParser.parse(raw, 20_000);
        assertThat(p.cv()).startsWith("# Mario Rossi").contains("## Esperienza");
        assertThat(p.changes()).containsExactly("Spostato SQL in alto");
        assertThat(p.gaps()).containsExactly("Kubernetes");
    }

    @Test
    void ilCvPuoArrivareComeElencoDiRighe() {
        CvTailorParser.Parsed p = CvTailorParser.parse("{\"cv\": [\"# Mario Rossi\", \"\", \"## Competenze\", \"- Java e SQL con Spring Boot\"], \"changes\": [], \"gaps\": []}", 20_000);
        assertThat(p.cv()).isEqualTo("# Mario Rossi\n\n## Competenze\n- Java e SQL con Spring Boot");
    }

    @Test
    void risposteInutilizzabiliSiRifiutanoConUnErrore502() {
        for (String raw : new String[]{null, "", "nessun json qui", "{\"cv\": \"troppo corto\"}", "{\"changes\": [\"a\"]}", "{rotto", "[1,2]"}) {
            assertThatThrownBy(() -> CvTailorParser.parse(raw, 20_000))
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).getStatus().value()).isEqualTo(502);
        }
    }

    @Test
    void listeELunghezzeHannoUnTetto() {
        StringBuilder changes = new StringBuilder();
        for (int i = 0; i < 10; i++) changes.append(i > 0 ? "," : "").append("\"modifica ").append(i).append("\"");
        String longLine = "x".repeat(600);
        CvTailorParser.Parsed p = CvTailorParser.parse("{\"cv\": " + quote(CV + "\n" + longLine) + ", \"changes\": [" + changes + "], \"gaps\": [\"" + longLine + "\"]}", 100);
        assertThat(p.changes()).hasSize(CvTailorParser.MAX_ITEMS);
        assertThat(p.gaps().get(0)).hasSize(CvTailorParser.MAX_ITEM_CHARS);
        assertThat(p.cv().length()).isLessThanOrEqualTo(100);
    }

    // ---------- controllo dei numeri ----------

    @Test
    void ilControlloSegnalaSoloINumeriCheNonSonoNeiDocumentiDelCandidato() {
        String sorgente = "Acme 2019-2023, ridotto i tempi del 30%. Team di 5 persone. Stipendio 1.000";
        assertThat(FactCheck.newNumbers("Acme 2019-2023, -30%, 5 persone, 1000", sorgente)).isEmpty();
        assertThat(FactCheck.newNumbers("Dal 2015 ho ridotto i tempi del 45% e guidato 12 persone", sorgente))
                .containsExactly("2015", "45%", "12");
    }

    @Test
    void ilControlloIgnoraIPuntiFinaliEHaUnTetto() {
        assertThat(FactCheck.newNumbers("Nel 2020. Poi 2021, 2022; 3 4 5 6 7 8 9", "niente")).hasSize(FactCheck.MAX_WARNINGS);
        assertThat(FactCheck.newNumbers("Nel 2020.", "anno 2020")).isEmpty();
    }

    // ---------- normalizzazione ----------

    @Test
    void laNormalizzazioneRiportaIntestazioniEElenchiAllaFormaStandard() {
        String raw = "**Mario Rossi**\n\n### Esperienza\n* Java\n• SQL\n– Docker\n\n\n\n## Lingue\n-  Italiano";
        assertThat(CvText.normalize(raw)).isEqualTo("Mario Rossi\n\n## Esperienza\n- Java\n- SQL\n- Docker\n\n## Lingue\n- Italiano");
    }

    @Test
    void ilTestoSiScomponeInBlocchi() {
        List<CvText.Block> b = CvText.parse(CV);
        assertThat(b.get(0)).isEqualTo(new CvText.Block(CvText.Type.TITLE, "Mario Rossi"));
        assertThat(b.get(1).type()).isEqualTo(CvText.Type.PARAGRAPH);
        assertThat(b.stream().filter(x -> x.type() == CvText.Type.HEADING).map(CvText.Block::text)).containsExactly("Esperienza", "Competenze");
        assertThat(b.stream().filter(x -> x.type() == CvText.Type.BULLET)).hasSize(3);
    }

    // ---------- esportazione ----------

    @Test
    void ilDocxEUnArchivioConLeParteObbligatorieETestoEscapato() throws Exception {
        byte[] docx = CvExporter.toDocx("CV <prova> & co", "# Mario & Rossi\n\n## Esperienza\n- Usa <b>tag</b> e \"virgolette\"\n- Riga con \u0001 controllo");
        Map<String, String> parts = unzip(docx);
        assertThat(parts).containsKeys("[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/styles.xml", "word/numbering.xml", "docProps/core.xml");
        String doc = parts.get("word/document.xml");
        assertThat(doc).contains("Mario &amp; Rossi", "&lt;b&gt;tag&lt;/b&gt;", "w:val=\"Title\"", "w:val=\"Heading1\"", "w:val=\"ListBullet\"")
                .doesNotContain("<b>").doesNotContain("\u0001");
        assertThat(parts.get("docProps/core.xml")).contains("CV &lt;prova&gt; &amp; co");
        // ogni parte è XML ben formato
        for (Map.Entry<String, String> e : parts.entrySet()) {
            assertThat(javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new ByteArrayInputStream(e.getValue().getBytes(StandardCharsets.UTF_8)))).as(e.getKey()).isNotNull();
        }
    }

    @Test
    void ilPdfHaTestoVeroPagineMultipleESimboliNonSupportatiSostituiti() throws Exception {
        StringBuilder content = new StringBuilder("# Mario Rossi\naccenti: è é à ù ò €\n\n## Esperienza\n");
        for (int i = 0; i < 80; i++) content.append("- Voce numero ").append(i).append(" con un testo abbastanza lungo da andare a capo almeno una volta nella riga del documento finale\n");
        content.append("\n## Altro\nSimbolo 😀 e freccia → fine");
        byte[] pdf = CvExporter.toPdf("CV prova", content.toString());
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            assertThat(doc.getDocumentInformation().getTitle()).isEqualTo("CV prova");
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Mario Rossi", "è é à ù ò €", "ESPERIENZA", "Voce numero 79", "freccia -> fine");
            assertThat(text).doesNotContain("😀");
        }
    }

    @Test
    void unaParolaPiuLargaDellaRigaNonFaFallireIlPdf() throws Exception {
        byte[] pdf = CvExporter.toPdf("t", "# Nome\n" + "a".repeat(400) + "\n- " + "b".repeat(300));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(doc)).contains("aaaaaaaaaa", "bbbbbbbbbb");
        }
    }

    @Test
    void ilNomeDelFileEPulito() {
        assertThat(CvVersionService.fileName("CV per Dev/Java: \"Acme\" <ok>")).isEqualTo("CV per Dev Java Acme ok");
        assertThat(CvVersionService.fileName("???")).isEqualTo("CV");
        assertThat(CvVersionService.fileName("CV per Alfa S.r.l.")).isEqualTo("CV per Alfa S.r.l");
        assertThat(CvVersionService.fileName("...")).isEqualTo("CV");
        assertThat(CvVersionService.fileName("è".repeat(200))).hasSize(80);
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private static Map<String, String> unzip(byte[] bytes) throws Exception {
        Map<String, String> out = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) out.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        }
        return out;
    }
}
