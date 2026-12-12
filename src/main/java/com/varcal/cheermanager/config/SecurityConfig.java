package com.varcal.cheermanager.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.varcal.cheermanager.security.JwtTokenFilter;
import com.varcal.cheermanager.security.RateLimitFilter;
import com.varcal.cheermanager.security.SesionCookieFilter;

@Configuration
public class SecurityConfig {

    private final JwtTokenFilter jwtTokenFilter;

    /** Origenes permitidos, separados por coma (app.cors.allowed-origins). */
    @Value("${app.cors.allowed-origins}")
    private String allowedOrigins;

    /** Limite de intentos por IP en login / recuperacion de clave (SEC-01). Ver RateLimitFilter. */
    private final RateLimitFilter rateLimitFilter;

    public SecurityConfig(JwtTokenFilter jwtTokenFilter,
            @Value("${app.seguridad.rate-limit.enabled:true}") boolean rateLimitActivo,
            @Value("${app.seguridad.rate-limit.login-max:20}") int loginMax,
            @Value("${app.seguridad.rate-limit.login-ventana-seg:300}") long loginVentanaSeg,
            @Value("${app.seguridad.rate-limit.forgot-max:5}") int forgotMax,
            @Value("${app.seguridad.rate-limit.forgot-ventana-seg:3600}") long forgotVentanaSeg,
            @Value("${app.seguridad.rate-limit.reset-max:10}") int resetMax,
            @Value("${app.seguridad.rate-limit.reset-ventana-seg:3600}") long resetVentanaSeg) {
        this.jwtTokenFilter = jwtTokenFilter;
        this.rateLimitFilter = new RateLimitFilter(rateLimitActivo,
                loginMax, loginVentanaSeg * 1000, forgotMax, forgotVentanaSeg * 1000,
                resetMax, resetVentanaSeg * 1000, System::currentTimeMillis);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private List<String> origenesPermitidos() {
        return Arrays.stream(allowedOrigins.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        List<String> origins = origenesPermitidos();
        configuration.setAllowedOrigins(origins);
        // PATCH faltaba: el frontend lo usa (p. ej. eliminar deportista) y el navegador
        // lo bloqueaba en el preflight.
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable()) // API stateless: Bearer o cookie HttpOnly (SesionCookieFilter: SameSite=Strict + Origin permitido en escrituras)
                .cors(cors -> {}) // usa corsConfigurationSource
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h
                        .contentTypeOptions(c -> {})
                        .frameOptions(f -> f.deny())
                        // La API solo devuelve JSON: ninguna fuente de contenido es necesaria.
                        .contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        // Spring solo envia HSTS sobre HTTPS, asi que no molesta en local.
                        .httpStrictTransportSecurity(x -> x.includeSubDomains(true).maxAgeInSeconds(31536000))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/api/**").permitAll()
                        .requestMatchers("/api/login", "/api/logout", "/api/refresh-token",
                                "/api/forgot-password", "/api/reset-password")
                        .permitAll()
                        // Pre-registro de la landing (sin sesion). La defensa esta en PreRegistroService.
                        .requestMatchers(HttpMethod.POST, "/api/public/preregistro", "/api/public/clubes/*/interesados")
                        .permitAll()
                        // Directorio publico "Unete": solo lectura, y solo muestra los clubes que aprobaron aparecer.
                        .requestMatchers(HttpMethod.GET, "/api/public/clubes", "/api/public/clubes/*").permitAll()
                        // Webhook de Wompi (sin sesion): WompiService valida el checksum del evento.
                        .requestMatchers(HttpMethod.POST, "/api/wompi/eventos").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(jwtTokenFilter, UsernamePasswordAuthenticationFilter.class)
                // Antes del filtro JWT: un atacante limitado no debe llegar ni a validar tokens ni a tocar la BD.
                .addFilterBefore(rateLimitFilter, JwtTokenFilter.class)
                // Primero de todos: convierte la cookie de sesion en Authorization para lo que sigue.
                .addFilterBefore(new SesionCookieFilter(origenesPermitidos()), RateLimitFilter.class);

        return http.build();
    }
}