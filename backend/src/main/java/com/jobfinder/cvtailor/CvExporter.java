package com.jobfinder.cvtailor;

import com.jobfinder.cvtailor.CvText.Block;
import com.jobfinder.cvtailor.CvText.Type;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Esporta il testo di un CV in DOCX (scritto a mano come archivio zip di file XML: nessuna libreria in più) e in PDF
 * (PDFBox, già presente per leggere i CV). Layout volutamente semplice, a una colonna e con testo vero: i programmi di
 * selezione automatica lo leggono senza problemi.
 */
final class CvExporter {

    private CvExporter() {}

    // ===================== DOCX =====================

    static byte[] toDocx(String title, String content) {
        List<Block> blocks = CvText.parse(content);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            put(zip, "[Content_Types].xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Default Extension="xml" ContentType="application/xml"/>
                    <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
                    <Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>
                    <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
                    </Types>""");
            put(zip, "_rels/.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                    <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
                    </Relationships>""");
            put(zip, "word/_rels/document.xml.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                    <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>
                    </Relationships>""");
            put(zip, "docProps/core.xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>%s</dc:title>
                    </cp:coreProperties>""".formatted(xml(title)));
            put(zip, "word/styles.xml", STYLES);
            put(zip, "word/numbering.xml", NUMBERING);
            put(zip, "word/document.xml", documentXml(blocks));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static String documentXml(List<Block> blocks) {
        StringBuilder sb = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""");
        for (Block b : blocks) {
            if (b.type() == Type.BLANK) continue;
            String style = switch (b.type()) {
                case TITLE -> "Title";
                case HEADING -> "Heading1";
                case BULLET -> "ListBullet";
                default -> null;
            };
            sb.append("<w:p>");
            if (style != null) sb.append("<w:pPr><w:pStyle w:val=\"").append(style).append("\"/></w:pPr>");
            sb.append("<w:r><w:t xml:space=\"preserve\">").append(xml(b.text())).append("</w:t></w:r></w:p>");
        }
        sb.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
                .append("<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"567\" w:footer=\"567\" w:gutter=\"0\"/>")
                .append("</w:sectPr></w:body></w:document>");
        return sb.toString();
    }

    private static final String STYLES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
            <w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:eastAsia="Calibri" w:cs="Calibri"/><w:sz w:val="21"/><w:szCs w:val="21"/><w:lang w:val="it-IT"/></w:rPr></w:rPrDefault>
            <w:pPrDefault><w:pPr><w:spacing w:after="80" w:line="259" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>
            <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/></w:style>
            <w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/>
            <w:pPr><w:spacing w:after="60"/></w:pPr><w:rPr><w:b/><w:sz w:val="36"/><w:szCs w:val="36"/></w:rPr></w:style>
            <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/>
            <w:pPr><w:keepNext/><w:pBdr><w:bottom w:val="single" w:sz="6" w:space="1" w:color="808080"/></w:pBdr><w:spacing w:before="240" w:after="100"/><w:outlineLvl w:val="0"/></w:pPr>
            <w:rPr><w:b/><w:caps/><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr></w:style>
            <w:style w:type="paragraph" w:styleId="ListBullet"><w:name w:val="List Bullet"/><w:basedOn w:val="Normal"/><w:qFormat/>
            <w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr><w:spacing w:after="40"/></w:pPr></w:style>
            </w:styles>""";

    private static final String NUMBERING = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
            <w:abstractNum w:abstractNumId="0"><w:multiLevelType w:val="hybridMultilevel"/>
            <w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="bullet"/><w:lvlText w:val="&#8226;"/><w:lvlJc w:val="left"/>
            <w:pPr><w:ind w:left="567" w:hanging="283"/></w:pPr><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri"/></w:rPr></w:lvl>
            </w:abstractNum>
            <w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num>
            </w:numbering>""";

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    /** Testo sicuro dentro un elemento XML: caratteri riservati sostituiti e caratteri vietati in XML 1.0 tolti. */
    static String xml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        s.codePoints().forEach(cp -> {
            if (cp == '&') sb.append("&amp;");
            else if (cp == '<') sb.append("&lt;");
            else if (cp == '>') sb.append("&gt;");
            else if (cp == '"') sb.append("&quot;");
            else if (cp == '\t' || cp == '\n' || cp == '\r' || (cp >= 0x20 && cp <= 0xD7FF) || (cp >= 0xE000 && cp <= 0xFFFD) || cp >= 0x10000) sb.appendCodePoint(cp);
        });
        return sb.toString();
    }

    // ===================== PDF =====================

    private static final float MARGIN = 56f;

    static byte[] toPdf(String title, String content) {
        List<Block> blocks = CvText.parse(content);
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDDocumentInformation info = new PDDocumentInformation();
            info.setTitle(pdfSafe(title, new PDType1Font(Standard14Fonts.FontName.HELVETICA)));
            doc.setDocumentInformation(info);
            PdfWriter w = new PdfWriter(doc);
            for (Block b : blocks) {
                switch (b.type()) {
                    case TITLE -> w.paragraph(b.text(), w.bold, 17f, 21f, 0f, 0f, 4f, false);
                    case HEADING -> w.heading(b.text().toUpperCase(java.util.Locale.ROOT));
                    case BULLET -> w.paragraph(b.text(), w.regular, 10f, 13f, 14f, 10f, 2f, true);
                    case BLANK -> w.space(5f);
                    default -> w.paragraph(b.text(), w.regular, 10f, 13f, 0f, 0f, 2f, false);
                }
            }
            w.close();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Testo adatto ai font standard del PDF (WinAnsi): i simboli che non esistono diventano «?», qualcuno ha un equivalente. */
    static String pdfSafe(String s, PDType1Font font) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(cp -> {
            String c = switch (cp) {
                case 0x2192 -> "->";
                case 0x2011, 0x2212 -> "-";
                case 0x25CF, 0x25AA, 0x2023 -> "•";
                case '\t' -> " ";
                default -> new String(Character.toChars(cp));
            };
            try {
                font.encode(c);
                sb.append(c);
            } catch (IllegalArgumentException | IOException e) {
                sb.append('?');
            }
        });
        return sb.toString();
    }

    /** Scrive a pagine A4 con andata a capo automatica. */
    private static final class PdfWriter {
        final PDDocument doc;
        final PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        final PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        PDPageContentStream cs;
        float y;
        final float width = PDRectangle.A4.getWidth();
        final float height = PDRectangle.A4.getHeight();

        PdfWriter(PDDocument doc) throws IOException {
            this.doc = doc;
            newPage();
        }

        void newPage() throws IOException {
            if (cs != null) cs.close();
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            cs = new PDPageContentStream(doc, page);
            y = height - MARGIN;
        }

        void ensure(float needed) throws IOException {
            if (y - needed < MARGIN) newPage();
        }

        void space(float h) {
            y -= h;
        }

        void heading(String text) throws IOException {
            ensure(40f);
            y -= 10f;
            String safe = pdfSafe(text, bold);
            cs.beginText();
            cs.setFont(bold, 11f);
            cs.newLineAtOffset(MARGIN, y);
            cs.showText(safe);
            cs.endText();
            y -= 4f;
            cs.setLineWidth(0.6f);
            cs.moveTo(MARGIN, y);
            cs.lineTo(width - MARGIN, y);
            cs.stroke();
            y -= 12f;
        }

        void paragraph(String text, PDType1Font font, float size, float leading, float indent, float bulletIndent, float after,
                       boolean bullet) throws IOException {
            float avail = width - 2 * MARGIN - indent;
            List<String> lines = wrap(pdfSafe(text, font), font, size, avail);
            ensure(leading * Math.min(lines.size(), 2));
            if (bullet) {
                cs.beginText();
                cs.setFont(font, size);
                cs.newLineAtOffset(MARGIN + bulletIndent - 10f, y - size);
                cs.showText("•");
                cs.endText();
            }
            for (String line : lines) {
                if (y - leading < MARGIN) newPage();
                cs.beginText();
                cs.setFont(font, size);
                cs.newLineAtOffset(MARGIN + indent, y - size);
                cs.showText(line);
                cs.endText();
                y -= leading;
            }
            y -= after;
        }

        void close() throws IOException {
            cs.close();
        }

        private static List<String> wrap(String text, PDType1Font font, float size, float maxWidth) throws IOException {
            List<String> lines = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            for (String word : text.split(" +")) {
                if (word.isEmpty()) continue;
                // una parola più larga della riga si spezza dove serve
                while (width(word, font, size) > maxWidth) {
                    int cut = word.length();
                    while (cut > 1 && width(word.substring(0, cut), font, size) > maxWidth) cut--;
                    if (current.length() > 0) {
                        lines.add(current.toString());
                        current.setLength(0);
                    }
                    lines.add(word.substring(0, cut));
                    word = word.substring(cut);
                }
                String candidate = current.length() == 0 ? word : current + " " + word;
                if (width(candidate, font, size) <= maxWidth) {
                    current.setLength(0);
                    current.append(candidate);
                } else {
                    lines.add(current.toString());
                    current.setLength(0);
                    current.append(word);
                }
            }
            if (current.length() > 0) lines.add(current.toString());
            if (lines.isEmpty()) lines.add("");
            return lines;
        }

        private static float width(String s, PDType1Font font, float size) throws IOException {
            return font.getStringWidth(s) / 1000f * size;
        }
    }
}
