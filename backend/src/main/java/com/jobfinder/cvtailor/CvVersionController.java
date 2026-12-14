package com.jobfinder.cvtailor;

import com.jobfinder.user.UserRepository;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** Versioni del CV dell'utente loggato: ogni operazione vale solo per le sue versioni. */
@RestController
@RequestMapping("/api/cv-versions")
public class CvVersionController {

    public record UpdateRequest(String title, String content) {}

    private final CvVersionService versions;
    private final UserRepository users;

    public CvVersionController(CvVersionService versions, UserRepository users) {
        this.versions = versions;
        this.users = users;
    }

    @GetMapping
    public List<CvVersionService.Version> list(Authentication auth, @RequestParam(required = false) Long adId) {
        return versions.list(userId(auth), adId);
    }

    /** Adattamento con l'IA: richiede IA attiva, consenso, quota e budget (una chiamata per versione). */
    @PostMapping("/generate")
    public ResponseEntity<CvVersionService.Version> generate(Authentication auth, @RequestBody CvVersionService.GenerateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(versions.generate(auth.getName(), body));
    }

    /** Versione a mano (senza IA): parte dal testo indicato o dal CV corrente. */
    @PostMapping
    public ResponseEntity<CvVersionService.Version> create(Authentication auth, @RequestBody CvVersionService.CreateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(versions.create(auth.getName(), body));
    }

    @GetMapping("/{id}")
    public CvVersionService.Version get(Authentication auth, @PathVariable long id) {
        return versions.get(userId(auth), id);
    }

    @PutMapping("/{id}")
    public CvVersionService.Version update(Authentication auth, @PathVariable long id, @RequestBody UpdateRequest body) {
        return versions.update(userId(auth), id, body.title(), body.content());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(Authentication auth, @PathVariable long id) {
        versions.delete(userId(auth), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/export")
    public ResponseEntity<byte[]> export(Authentication auth, @PathVariable long id, @RequestParam String format) {
        CvVersionService.Export file = versions.export(userId(auth), id, format);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(file.mediaType()))
                .body(file.bytes());
    }

    private long userId(Authentication auth) {
        return users.findByUsername(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Utente non trovato")).getId();
    }
}
