package com.sahayak.auth;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.util.List;
import java.util.stream.Stream;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http,
                                    TokenAuthFilter tokenAuthFilter,
                                    @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl)
            throws Exception {
        http.csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsSource(frontendUrl)))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Internal re-entries the server makes itself (finishing a streamed
                        // reply, rendering an error). A visitor cannot start one, and the
                        // original request was already checked — re-checking only produced
                        // "Access Denied" noise after every stream that ended in an error.
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers(
                                "/api/health",
                                "/api/auth/register",
                                "/api/auth/login",
                                "/api/auth/forgot",
                                "/api/auth/reset",
                                "/api/contact",
                                "/api/integrations/linkedin/callback",
                                "/api/integrations/github/callback",
                                "/api/integrations/google-calendar/callback",
                                "/api/integrations/composio-gmail/callback",
                                // OpenRouter sends the browser back here after sign-in; the
                                // random state in the path is what proves it's ours.
                                "/api/keys/openrouter/callback/**",
                                "/error")
                        .permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((req, res, ex) -> writeJson(res, 401, "Please log in first."))
                        .accessDeniedHandler((req, res, ex) -> writeJson(res, 403, "You are not allowed to do that.")))
                .addFilterBefore(tokenAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private CorsConfigurationSource corsSource(String frontendUrl) {
        CorsConfiguration config = new CorsConfiguration();
        // Browsers use whichever hostname the user typed — allow BOTH the bare
        // domain and its www twin, or every POST from the other one 403s.
        String twin = frontendUrl.contains("://www.")
                ? frontendUrl.replaceFirst("://www\\.", "://")
                : frontendUrl.replaceFirst("://", "://www.");
        config.setAllowedOrigins(Stream.of(frontendUrl, twin, "http://localhost:5173", "http://127.0.0.1:5173")
                .distinct().toList());
        // PUT was missing, silently 403-ing the ONLY PUT in the app (saving a
        // BYOK key) when the browser's Origin makes the request look
        // cross-origin behind the nginx proxy.
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    private static void writeJson(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
