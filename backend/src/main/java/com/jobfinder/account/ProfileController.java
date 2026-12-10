package com.jobfinder.account;

import com.jobfinder.common.ApiException;
import com.jobfinder.user.User;
import com.jobfinder.user.UserDto;
import com.jobfinder.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Profilo dell'utente loggato: nome, cognome ed email (lo username non cambia). */
@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    public record ProfileUpdate(@Size(max = 100, message = "Nome troppo lungo") String firstName,
                                @Size(max = 100, message = "Cognome troppo lungo") String lastName,
                                @NotBlank(message = "L'email è obbligatoria")
                                @Email(message = "Email non valida") @Size(max = 255) String email) {}

    private final UserRepository users;

    public ProfileController(UserRepository users) {
        this.users = users;
    }

    @PutMapping
    @Transactional
    public UserDto update(Authentication auth, @Valid @RequestBody ProfileUpdate req) {
        User u = users.findByUsername(auth.getName()).orElseThrow(() -> ApiException.notFound("Utente non trovato"));
        String email = req.email().trim().toLowerCase();
        users.findByUsernameIgnoreCaseOrEmailIgnoreCase(email, email)
                .filter(other -> !other.getId().equals(u.getId()))
                .ifPresent(other -> { throw ApiException.badRequest("Questa email è già usata da un altro utente"); });
        u.setFirstName(blankToNull(req.firstName()));
        u.setLastName(blankToNull(req.lastName()));
        u.setEmail(email);
        u.touch();
        return UserDto.from(users.save(u));
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
