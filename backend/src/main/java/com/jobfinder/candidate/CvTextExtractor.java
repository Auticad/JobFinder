package com.jobfinder.candidate;

import com.jobfinder.common.ApiException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Riconosce il tipo di un CV dal contenuto (non dall'estensione né dal tipo dichiarato dal browser) ed estrae il testo.
 * <p>
 * Un file caricato è input ostile: si controllano formato, pagine, dimensione scompattata e tempo di lettura.
 * Il DOCX è uno zip di XML: lo si legge direttamente, con un parser che non accetta DTD né entità esterne,
 * senza una libreria Office (meno codice esposto). Le macro (vbaProject.bin) fanno rifiutare il file.
 */
@Component
public class CvTextExtractor {

    private static final Logger log = LoggerFactory.getLogger(CvTextExtractor.class);

    public enum Kind {
        PDF("application/pdf", "pdf"),
        DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx");

        public final String contentType;
        public final String extension;

        Kind(String contentType, String extension) {
            this.contentType = contentType;
            this.extension = extension;
        }
    }

    public record Extracted(Kind kind, String text, boolean truncated, int pages) {}

    public static final int MAX_PAGES = 30;
    public static final int MAX_TEXT_CHARS = 60_000;
    public static final int MIN_TEXT_CHARS = 50;
    static final long MAX_DOCX_TOTAL_BYTES = 40L * 1024 * 1024;
    static final int MAX_DOCX_PART_BYTES = 20 * 1024 * 1024;
    static final int MAX_DOCX_ENTRIES = 2000;
    static final int PARSE_TIMEOUT_SECONDS = 20;
    private static final Pattern HEADER_PART = Pattern.compile("word/header\\d*\\.xml");
    private static final String W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "cv-parser");
        t.setDaemon(true);
        return t;
    });

    /** Tipo del file dai primi byte, oppure null se non è né PDF né DOCX. */
    public static Kind detect(byte[] d) {
        if (d == null || d.length < 8) return null;
        int limit = Math.min(d.length - 5, 1024);
        for (int i = 0; i <= limit; i++) {
            if (d[i] == '%' && d[i + 1] == 'P' && d[i + 2] == 'D' && d[i + 3] == 'F' && d[i + 4] == '-') return Kind.PDF;
        }
        if (d[0] == 'P' && d[1] == 'K' && d[2] == 3 && d[3] == 4) return Kind.DOCX;
        return null;
    }

    /** Numero di pagine di un PDF già accettato al caricamento; null se non si riesce a contarle. */
    public static Integer pageCount(byte[] pdf) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public Extracted extract(byte[] data) {
        Kind kind = detect(data);
        if (kind == null) {
            throw unprocessable("Formato non supportato: carica un file PDF o DOCX");
        }
        Future<Extracted> job = pool.submit(() -> kind == Kind.PDF ? readPdf(data) : readDocx(data));
        Extracted result;
        try {
            result = job.get(PARSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            job.cancel(true);
            log.warn("Lettura del CV interrotta: tempo massimo superato");
            throw unprocessable("Il file è troppo complesso da leggere");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unprocessable("Lettura interrotta, riprova");
        } catch (ExecutionException e) {
            Throwable c = e.getCause();
            if (c instanceof ApiException api) throw api;
            // nessun dettaglio del file nel log: solo il tipo di errore
            log.info("CV non leggibile ({}): {}", kind, c == null ? "?" : c.getClass().getSimpleName());
            throw unprocessable(kind == Kind.PDF
                    ? "Non riesco a leggere questo PDF: è danneggiato o protetto da password"
                    : "Non riesco a leggere questo DOCX: è danneggiato o non è un documento Word valido");
        }
        if (result.text().length() < MIN_TEXT_CHARS) {
            throw unprocessable(kind == Kind.PDF
                    ? "Nel PDF non c'è testo selezionabile (forse è una scansione): carica una versione con testo"
                    : "Nel documento c'è troppo poco testo per essere un CV");
        }
        return result;
    }

    // ---------- PDF ----------

    private Extracted readPdf(byte[] data) throws IOException {
        try (PDDocument doc = Loader.loadPDF(data)) {
            int pages = doc.getNumberOfPages();
            if (pages > MAX_PAGES) {
                throw unprocessable("Il PDF ha " + pages + " pagine: il massimo è " + MAX_PAGES);
            }
            PDFTextStripper stripper = new PDFTextStripper();
            String raw = stripper.getText(doc);
            return finish(Kind.PDF, raw, pages);
        }
    }

    // ---------- DOCX ----------

    private Extracted readDocx(byte[] data) throws IOException, XMLStreamException {
        byte[] body = null;
        List<byte[]> headers = new ArrayList<>();
        long total = 0;
        int entries = 0;
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (++entries > MAX_DOCX_ENTRIES) throw unprocessable("Il documento contiene troppi elementi");
                String name = e.getName();
                if (name.equalsIgnoreCase("word/vbaProject.bin")) {
                    throw unprocessable("Il documento contiene macro: salvalo come DOCX senza macro o come PDF");
                }
                boolean keep = name.equals("word/document.xml") || HEADER_PART.matcher(name).matches();
                CappedBytes part = readCapped(zin, keep ? MAX_DOCX_PART_BYTES : 0, MAX_DOCX_TOTAL_BYTES - total);
                total += part.size;
                if (total > MAX_DOCX_TOTAL_BYTES) throw unprocessable("Il documento è troppo grande una volta scompattato");
                if (keep) {
                    if (part.truncated) throw unprocessable("Il documento è troppo grande una volta scompattato");
                    if (name.equals("word/document.xml")) body = part.bytes;
                    else headers.add(part.bytes);
                }
            }
        }
        if (body == null) throw unprocessable("Non è un documento Word valido");
        StringBuilder text = new StringBuilder();
        for (byte[] h : headers) {
            text.append(wordText(h)).append('\n');
        }
        text.append(wordText(body));
        return finish(Kind.DOCX, text.toString(), 0);
    }

    private record CappedBytes(byte[] bytes, long size, boolean truncated) {}

    /** Legge una voce dello zip contando i byte scompattati; conserva il contenuto solo fino a keepMax. */
    private static CappedBytes readCapped(InputStream in, int keepMax, long budget) throws IOException {
        java.io.ByteArrayOutputStream keep = keepMax > 0 ? new java.io.ByteArrayOutputStream() : null;
        byte[] buf = new byte[8192];
        long size = 0;
        boolean truncated = false;
        int n;
        while ((n = in.read(buf)) > 0) {
            size += n;
            if (size > budget) return new CappedBytes(null, size, true);
            if (keep != null) {
                if (keep.size() + n > keepMax) truncated = true;
                else keep.write(buf, 0, n);
            }
        }
        return new CappedBytes(keep != null ? keep.toByteArray() : null, size, truncated);
    }

    private static XMLInputFactory safeFactory() {
        XMLInputFactory f = XMLInputFactory.newFactory();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        f.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
        return f;
    }

    /** Testo di una parte WordprocessingML: w:t, tabulazioni, a capo e fine paragrafo; i blocchi "Fallback" (doppioni) si saltano. */
    static String wordText(byte[] xml) throws XMLStreamException {
        XMLStreamReader r = safeFactory().createXMLStreamReader(new ByteArrayInputStream(xml));
        StringBuilder sb = new StringBuilder();
        int skipDepth = 0;
        try {
            while (r.hasNext()) {
                int ev = r.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    String local = r.getLocalName();
                    if (skipDepth > 0) { skipDepth++; continue; }
                    if ("Fallback".equals(local)) { skipDepth = 1; continue; }
                    if (!W_NS.equals(r.getNamespaceURI())) continue;
                    switch (local) {
                        case "t" -> sb.append(r.getElementText());   // consuma anche il relativo END_ELEMENT
                        case "tab" -> sb.append('\t');
                        case "br", "cr" -> sb.append('\n');
                        default -> { }
                    }
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    if (skipDepth > 0) { skipDepth--; continue; }
                    if (W_NS.equals(r.getNamespaceURI())) {
                        String local = r.getLocalName();
                        if ("p".equals(local)) sb.append('\n');
                        else if ("tc".equals(local)) sb.append('\t');
                    }
                }
            }
        } finally {
            r.close();
        }
        return sb.toString();
    }

    // ---------- comune ----------

    private static Extracted finish(Kind kind, String raw, int pages) {
        String text = TextCleaner.document(raw);
        boolean truncated = text.length() > MAX_TEXT_CHARS;
        if (truncated) text = text.substring(0, MAX_TEXT_CHARS);
        return new Extracted(kind, text, truncated, pages);
    }

    private static ApiException unprocessable(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
