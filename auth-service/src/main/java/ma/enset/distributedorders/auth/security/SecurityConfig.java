package ma.enset.distributedorders.auth.security;

import ma.enset.distributedorders.auth.jwt.JwtKeySource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    /**
     * Verification uses the public half of the very pair this service signs with, so the
     * service protects its own administrative endpoints with the same mechanism the
     * gateway uses for everything else - no shared secret, no second trust domain.
     */
    @Bean
    public JwtDecoder jwtDecoder(JwtKeySource keySource,
                                 @Value("${app.jwt.issuer:distributed-order-system}") String issuer) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(keySource.getPublicKey()).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }

    /**
     * Only the endpoints an unauthenticated client needs are public. {@code /me} is not
     * among them: it is meant to report who the presented token belongs to, so Spring
     * Security has to have validated that token first.
     */
    @Bean
    public SecurityFilterChain authFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .cors(Customizer.withDefaults())
            .authorizeHttpRequests(reg -> reg
                .requestMatchers(
                        "/api/auth/login",
                        "/api/auth/refresh",
                        "/api/auth/introspect",
                        "/api/auth/jwks",
                        "/oauth2/jwks",
                        "/api/auth/.well-known/**",
                        "/h2-console/**",
                        "/actuator/health").permitAll()
                .anyRequest().authenticated())
            .oauth2ResourceServer(resource -> resource.jwt(Customizer.withDefaults()));
        return http.build();
    }

    /**
     * JWKS served as a function route so the key set is produced from the live
     * {@link JwtKeySource} rather than copied into a static file that drifts on rotation.
     */
    @Bean
    public RouterFunction<ServerResponse> jwksRoute(JwtKeySource keySource) {
        return RouterFunctions.route()
                .GET("/oauth2/jwks", req -> jwks(keySource))
                .GET("/api/auth/jwks", req -> jwks(keySource))
                .build();
    }

    private ServerResponse jwks(JwtKeySource keySource) {
        return ServerResponse.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(keySource.toJwksJson());
    }
}
