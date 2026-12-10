package com.jobfinder.candidate;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** File di prova generati al volo: PDF e DOCX validi e alcuni file ostili. */
public final class CvFixtures {

    private CvFixtures() {}

    static final String W = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";

    static byte[] pdf(int pages, String... lines) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int p = 0; p < pages; p++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                if (p == 0 && lines.length > 0) {
                    try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                        cs.beginText();
                        cs.setFont(font, 11);
                        cs.setLeading(14);
                        cs.newLineAtOffset(50, 750);
                        for (String l : lines) {
                            cs.showText(l);
                            cs.newLine();
                        }
                        cs.endText();
                    }
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** PDF con del testo e un numero di righe tale da superare la soglia minima. */
    public static byte[] cvPdf(String name) throws Exception {
        return pdf(1, name, "Sviluppatore Java con esperienza in Spring Boot e PostgreSQL",
                "Competenze: Java, SQL, Docker, React", "Lingue: italiano, inglese");
    }

    static String paragraph(String text) {
        return "<w:p><w:r><w:t>" + text + "</w:t></w:r></w:p>";
    }

    static byte[] docx(String bodyXml, String... headerXml) throws Exception {
        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>".getBytes(StandardCharsets.UTF_8));
        parts.put("word/document.xml", ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document " + W + "><w:body>" + bodyXml + "</w:body></w:document>").getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < headerXml.length; i++) {
            parts.put("word/header" + (i + 1) + ".xml", ("<?xml version=\"1.0\"?><w:hdr " + W + ">" + headerXml[i] + "</w:hdr>").getBytes(StandardCharsets.UTF_8));
        }
        return zip(parts);
    }

    static byte[] cvDocx(String name) throws Exception {
        return docx(paragraph(name) + paragraph("Sviluppatore Java con esperienza in Spring Boot e PostgreSQL")
                + paragraph("Competenze: Java, SQL, Docker, React"));
    }

    static byte[] zip(Map<String, byte[]> parts) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (var e : parts.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
