package com.jobfinder.security;

import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

/**
 * Autentica le richieste con il token JWT, che arriva nel cookie di sessione (browser) oppure
 * nell'intestazione "Authorization: Bearer" (strumenti, test, Swagger). Il token non vale se l'utente è
 * disattivato o se la password è stata cambiata (o reimpostata dall'admin) dopo la sua emissione.
 * Chi ha una password temporanea può solo leggere i propri dati e cambiarla.
 * Con il cookie, le richieste che modificano dati richiedono anche il valore anti-CSRF (vedi {@link CsrfGuard}).
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    /** Unici indirizzi permessi finché la password temporanea non è stata cambiata. */
    private static final Set<String> ALLOWED_WITH_TEMP_PASSWORD = Set.of("/api/auth/me", "/api/auth/change-password");

    /** Indirizzi che non usano la sessione esistente: il cookie non li autentica (e non serve il valore CSRF). */
    private static final Set<String> COOKIE_EXEMPT = Set.of("/api/auth/login", "/api/auth/forgot-password",
            "/api/auth/reset-password", "/api/auth/refresh", "/api/auth/logout");

    private final JwtService jwtService;
    private final UserRepository users;
    private final SessionCookies cookies;
    private final CsrfGuard csrf;

    public JwtAuthFilter(JwtService jwtService, UserRepository users, SessionCookies cookies, CsrfGuard csrf) {
        this.jwtService = jwtService;
        this.users = users;
        this.cookies = cookies;
        this.csrf = csrf;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        String raw = null;
        boolean viaCookie = false;
        if (header != null && header.startsWith("Bearer ")) {
            raw = header.substring(7);
        } else if (!COOKIE_EXEMPT.contains(request.getRequestURI())) {
            raw = cookies.readSession(request);
            viaCookie = raw != null;
        }
        if (raw != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            JwtService.TokenInfo token = jwtService.validate(raw);
            User user = token == null ? null : users.findByUsername(token.username()).orElse(null);
            if (user != null && user.isEnabled() && issuedAfterPasswordChange(token, user)) {
                if (viaCookie && csrf.isUnsafe(request) && !csrf.valid(request, user.getUsername())) {
                    response.setStatus(HttpStatus.FORBIDDEN.value());
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    response.getWriter().write("{\"message\":\"Richiesta non valida: ricarica la pagina e riprova\","
                            + "\"code\":\"CSRF\"}");
                    return;
                }
                if (user.isMustChangePassword() && !ALLOWED_WITH_TEMP_PASSWORD.contains(request.getRequestURI())) {
                    response.setStatus(HttpStatus.FORBIDDEN.value());
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    response.getWriter().write("{\"message\":\"Devi cambiare la password temporanea prima di continuare\","
                            + "\"code\":\"PASSWORD_CHANGE_REQUIRED\"}");
                    return;
                }
                var principal = org.springframework.security.core.userdetails.User
                        .withUsername(user.getUsername()).password(user.getPassword())
                        .authorities(List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))).build();
                var auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
                auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        }
        chain.doFilter(request, response);
    }

    /** Il token (precisione al secondo) deve essere stato emesso non prima dell'ultimo cambio di password. */
    private static boolean issuedAfterPasswordChange(JwtService.TokenInfo token, User user) {
        if (user.getPasswordChangedAt() == null) return true;
        if (token.issuedAt() == null) return false;
        long changed = user.getPasswordChangedAt().atZone(ZoneId.systemDefault()).toEpochSecond();
        return token.issuedAt().getEpochSecond() >= changed;
    }
}
