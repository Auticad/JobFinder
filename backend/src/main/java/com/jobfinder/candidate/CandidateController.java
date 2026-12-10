package com.jobfinder.candidate;

import com.jobfinder.user.UserRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Profilo del candidato e CV. Ogni operazione vale solo per i dati dell'utente loggato. */
@RestController
@RequestMapping("/api/candidate")
public class CandidateController {

    private final CandidateProfileService profiles;
    private final CvService cvs;
    private final CandidateDataService data;
    private final ProfileDraftService drafts;
    private final UserRepository users;

    public CandidateController(CandidateProfileService profiles, CvService cvs, CandidateDataService data,
                               ProfileDraftService drafts, UserRepository users) {
        this.profiles = profiles;
        this.drafts = drafts;
        this.cvs = cvs;
        this.data = data;
        this.users = users;
    }

    // ---------- profilo ----------

    @GetMapping("/profile")
    public CandidateProfileService.Profile profile(Authentication auth) {
        return profiles.get(userId(auth));
    }

    @PutMapping("/profile")
    public CandidateProfileService.Profile saveProfile(Authentication auth, @RequestBody CandidateProfileService.Profile body) {
        return profiles.save(userId(auth), body);
    }

    /** Bozza del profilo dal CV corrente (usa l'IA, serve il consenso): non salva nulla. */
    @PostMapping("/profile/draft")
    public ProfileDraftService.Draft draft(Authentication auth) {
        return drafts.draft(userId(auth));
    }

    /** Elimina CV, profilo, lettere, valutazioni, punteggi e risposte in cache dell'IA dell'utente. */
    @DeleteMapping
    public ResponseEntity<Void> deleteAll(Authentication auth) {
        data.deleteAll(userId(auth));
        return ResponseEntity.noContent().build();
    }

    // ---------- CV ----------

    @GetMapping("/cv")
    public List<CvService.CvInfo> list(Authentication auth) {
        return cvs.list(userId(auth));
    }

    @PostMapping(value = "/cv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public CvService.UploadResult upload(Authentication auth, @RequestParam("file") MultipartFile file) throws IOException {
        return cvs.upload(userId(auth), file.getOriginalFilename(), file.getBytes());
    }

    @GetMapping("/cv/{id}/text")
    public Map<String, String> text(Authentication auth, @PathVariable long id) {
        return Map.of("text", cvs.text(userId(auth), id));
    }

    @GetMapping("/cv/{id}/file")
    public ResponseEntity<byte[]> download(Authentication auth, @PathVariable long id) {
        CvService.CvFile f = cvs.file(userId(auth), id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(f.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(f.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(f.content());
    }

    @PutMapping("/cv/{id}/current")
    public CvService.UploadResult makeCurrent(Authentication auth, @PathVariable long id) {
        return cvs.setCurrent(userId(auth), id);
    }

    @DeleteMapping("/cv/{id}")
    public ResponseEntity<Void> deleteCv(Authentication auth, @PathVariable long id) {
        cvs.delete(userId(auth), id);
        return ResponseEntity.noContent().build();
    }

    private long userId(Authentication auth) {
        return users.findByUsername(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Utente non trovato")).getId();
    }
}
