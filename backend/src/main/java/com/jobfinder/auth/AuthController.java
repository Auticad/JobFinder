package com.jobfinder.auth;

import com.jobfinder.account.PasswordPolicy;
import com.jobfinder.account.PasswordResetService;
import com.jobfinder.common.ApiException;
import com.jobfinder.security.LoginAttemptService;
import com.jobfinder.user.User;
import com.jobfinder.user.UserDto;
import com.jobfinder.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record ChangePasswordRequest(@NotBlank(message = "Inserisci la password attuale") String currentPassword,
                                        @NotBlank(message = "Inserisci la nuova password") String newPassword) {}

    public record ForgotPasswordRequest(String login) {}

    public record ResetPasswordRequest(@NotBlank(message = "Link non valido") String token,
                                       @NotBlank(message = "Inserisci la nuova password") String newPassword) {}

    private final AuthenticationManager authenticationManager;
    private final SessionService sessions;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final PasswordResetService resets;
    private final LoginAttemptService attempts;

    public AuthController(AuthenticationManager authenticationManager, SessionService sessions,
                          UserRepository users, PasswordEncoder encoder, PasswordResetService resets,
                          LoginAttemptService attempts) {
        this.authenticationManager = authenticationManager;
        this.sessions = sessions;
        this.users = users;
        this.encoder = encoder;
        this.resets = resets;
        this.attempts = attempts;
    }

    @PostMapping("/login")
    @Transactional
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http,
                               HttpServletResponse response) {
        String login = request.username().trim();
        String ip = http.getRemoteAddr();
        attempts.checkAllowed(login, ip);
        Authentication auth;
        try {
            auth = authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(login, request.password()));
        } catch (AuthenticationException e) {
            attempts.failed(login, ip);
            throw e;
        }
        attempts.succeeded(login);
        User user = findUser(auth.getName());
        user.setLastLoginAt(LocalDateTime.now());
        users.save(user);
        return sessions.start(user, response);
    }

    /** Rinnova la sessione con il cookie di rinnovo (a rotazione). Richiede il valore anti-CSRF dell'utente. */
    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(HttpServletRequest request, HttpServletResponse response) {
        SessionService.RefreshResult result = sessions.refresh(request, response);
        return switch (result.outcome()) {
            case OK -> ResponseEntity.ok(UserDto.from(result.user()));
            case CSRF -> ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "Richiesta non valida: ricarica la pagina e riprova", "code", "CSRF"));
            case INVALID -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Sessione scaduta, effettua di nuovo l'accesso"));
        };
    }

    /** Chiude la sessione: revoca il rinnovo e cancella i cookie. Non richiede CSRF (al peggio disconnette). */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.end(request, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public UserDto me(Authentication authentication) {
        return UserDto.from(findUser(authentication.getName()));
    }

    /**
     * Cambio password (anche quella temporanea del primo accesso). Le altre sessioni aperte scadono;
     * la risposta contiene un nuovo token per continuare.
     */
    @PostMapping("/change-password")
    @Transactional
    public LoginResponse changePassword(Authentication authentication, @Valid @RequestBody ChangePasswordRequest req,
                                        HttpServletResponse response) {
        User user = findUser(authentication.getName());
        // 400 e non 401: il client tratta 401 come sessione scaduta
        if (!encoder.matches(req.currentPassword(), user.getPassword())) {
            throw ApiException.badRequest("La password attuale non è corretta");
        }
        if (req.currentPassword().equals(req.newPassword())) {
            throw ApiException.badRequest("La nuova password deve essere diversa da quella attuale");
        }
        PasswordPolicy.check(req.newPassword(), user.getUsername());
        user.changePassword(encoder.encode(req.newPassword()), false);
        users.save(user);
        sessions.revokeAll(user.getId());
        return sessions.start(user, response);
    }

    /** Invia il link di recupero se l'utente esiste; la risposta è sempre la stessa. */
    @PostMapping("/forgot-password")
    public Map<String, String> forgotPassword(@RequestBody ForgotPasswordRequest req) {
        resets.request(req.login());
        return Map.of("message", "Se l'utente esiste, riceverà un'email con il link per scegliere una nuova password.");
    }

    @GetMapping("/reset-password/check")
    public Map<String, String> checkReset(@RequestParam String token) {
        return Map.of("username", resets.check(token));
    }

    @PostMapping("/reset-password")
    public Map<String, String> resetPassword(@Valid @RequestBody ResetPasswordRequest req) {
        resets.reset(req.token(), req.newPassword());
        return Map.of("message", "Password aggiornata: ora puoi accedere con la nuova password.");
    }

    private User findUser(String username) {
        return users.findByUsername(username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Utente non trovato"));
    }
}
