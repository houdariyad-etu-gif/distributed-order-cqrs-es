package ma.enset.distributedorders.gateway.security;

import org.slf4j.MDC;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Turns the validated JWT into headers a plain servlet service can read without holding a
 * signing key, and stamps every hop with one correlation id so a command can be followed
 * across Kafka topics into its projections.
 */
@Component
public class JwtHeaderRelayFilter implements GlobalFilter, Ordered {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USER_ROLES = "X-User-Roles";
    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String correlationId = exchange.getRequest().getHeaders().getFirst(HEADER_CORRELATION_ID);
        if (correlationId == null || correlationId.isBlank()) {
            correlationId = UUID.randomUUID().toString();
        }
        final String corrId = correlationId;

        return exchange.getPrincipal().flatMap(principal -> {
            ServerHttpRequest.Builder mutated = exchange.getRequest().mutate()
                    .header(HEADER_CORRELATION_ID, corrId);

            if (principal instanceof JwtAuthenticationToken jwtAuth) {
                Jwt jwt = jwtAuth.getToken();
                mutated.header(HEADER_USER_ID, nullToEmpty(jwt.getSubject()));
                mutated.header(HEADER_USER_ROLES, roles(jwt));
                MDC.put("correlationId", corrId);
            }

            return chain.filter(exchange.mutate().request(mutated.build()).build())
                    .doFinally(signal -> MDC.remove("correlationId"));
        }).switchIfEmpty(
            chain.filter(exchange.mutate()
                    .request(exchange.getRequest().mutate()
                            .header(HEADER_CORRELATION_ID, corrId).build())
                    .build())
        );
    }

    /** The {@code roles} claim is a JSON array; a header needs a flat comma-separated list. */
    private static String roles(Jwt jwt) {
        Object raw = jwt.getClaims().get("roles");
        if (raw instanceof Collection<?> collection) {
            return collection.stream()
                    .map(String::valueOf)
                    .collect(Collectors.joining(","));
        }
        return raw == null ? "" : String.valueOf(raw);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    @Override
    public int getOrder() {
        // After security (the JWT must already be resolved) but before the routing filter.
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }
}
