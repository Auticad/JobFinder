package com.jobfinder.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Documentazione delle API generata dal codice (springdoc): JSON su /api/docs, pagina interattiva su
 * /api/docs/ui. Per provare le chiamate protette: POST /api/auth/login, poi "Authorize" con il token.
 * In produzione è spenta (SWAGGER_ENABLED=false).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI jobFinderOpenApi(@Value("${app.version:1.0.0}") String version) {
        return new OpenAPI()
                .info(new Info().title("JobFinder API").version(version)
                        .description("API del portale JobFinder: autenticazione, robot di ricerca, annunci, "
                                + "candidature, notifiche e amministrazione."))
                // indirizzo relativo: le prove da Swagger UI vanno allo stesso host da cui si apre la pagina
                .servers(java.util.List.of(new Server().url("/").description("Questo server")))
                .components(new Components().addSecuritySchemes("bearer", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }
}
