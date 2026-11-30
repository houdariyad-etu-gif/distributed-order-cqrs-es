package ma.enset.distributedorders.gateway.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.server.SecurityWebFilterChain;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;

/**
 * Security terminates here, not in the business services.
 *
 * <p>The gateway validates the RSA signature against auth-service's JWKS endpoint, so it
 * never holds a secret capable of minting tokens. {@link JwtHeaderRelayFilter} then
 * forwards the identity to downstream services as headers.
 *
 * <p>The honest limitation of that design: a request that reaches a service port directly
 * bypasses authorisation entirely. In a real deployment service ports stay unpublished;
 * docker-compose publishes them only so the exam can be demonstrated service by service.
 */
@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    @Value("${app.security.jwk-set-uri:http://localhost:9000/oauth2/jwks}")
    private String jwkSetUri;

    @Value("${app.security.issuer:distributed-order-system}")
    private String issuer;

    @Value("${app.security.permit-all:/api/auth/login,/api/auth/refresh,/api/auth/jwks,/oauth2/jwks,/actuator/health}")
    private List<String> permitAll;

    @Bean
    public ReactiveJwtDecoder jwtDecoder() {
        // Reactive, because the gateway is a WebFlux application: ServerHttpSecurity's JWT
        // support will not accept the servlet JwtDecoder.
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }

    @Bean
    public SecurityWebFilterChain gatewaySecurityWebFilterChain(ServerHttpSecurity http,
                                                                ReactiveJwtDecoder jwtDecoder) {
        http
            .csrf(ServerHttpSecurity.CsrfSpec::disable)
            .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
            .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
            .cors(Customizer.withDefaults())
            .authorizeExchange(exchange -> exchange
                .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .pathMatchers(permitAll.toArray(new String[0])).permitAll()
                .pathMatchers("/actuator/**").permitAll()
                // Writes mutate aggregates: ADMIN only. Reads are open to any
                // authenticated principal; tighten per-role once real users exist.
                .pathMatchers(HttpMethod.POST, "/api/commands/**").hasRole("ADMIN")
                .pathMatchers(HttpMethod.PUT, "/api/commands/**").hasRole("ADMIN")
                .pathMatchers(HttpMethod.PATCH, "/api/commands/**").hasRole("ADMIN")
                .pathMatchers("/api/orders/**").authenticated()
                .anyExchange().authenticated())
            .oauth2ResourceServer(resource -> resource.jwt(jwt ->
                    jwt.jwtDecoder(jwtDecoder).jwtAuthenticationConverter(roleAwareConverter())));

        return http.build();
    }

    /**
     * Spring turns a JWT's {@code scope} claim into {@code SCOPE_*} authorities, which no
     * {@code hasRole} check can ever match. auth-service emits a {@code roles} claim instead,
     * so the gateway translates it into {@code ROLE_*} authorities itself.
     *
     * <p>The converter is a plain lambda rather than JwtAuthenticationConverter: the gateway
     * is a WebFlux application, so its JwtSpec only accepts a converter to Mono.
     */
    private Converter<Jwt, Mono<AbstractAuthenticationToken>> roleAwareConverter() {
        return jwt -> {
            List<GrantedAuthority> authorities = new ArrayList<>();
            if (jwt.getClaims().getOrDefault("roles", List.of()) instanceof List<?> roles) {
                for (Object role : roles) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
                }
            }
            return Mono.just(new JwtAuthenticationToken(jwt, authorities));
        };
    }
}
