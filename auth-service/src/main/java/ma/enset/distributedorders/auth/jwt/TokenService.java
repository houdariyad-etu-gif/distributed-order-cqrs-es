package ma.enset.distributedorders.auth.jwt;

import ma.enset.distributedorders.auth.domain.Role;
import ma.enset.distributedorders.auth.domain.UserAccount;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Mints and reads this system's tokens.
 *
 * <p>Access and refresh tokens share the signing key but carry a {@code token_type} claim,
 * and {@code /refresh} refuses anything that is not a refresh token. That check is what
 * stops a leaked 30-minute access token from being silently extended forever, which is the
 * usual way hand-rolled JWT auth leaks long-lived credentials.
 */
@Service
public class TokenService {

    public static final String CLAIM_TOKEN_TYPE = "token_type";
    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";
    public static final String AUDIENCE = "distributed-order-system";

    private final NimbusJwtEncoder encoder;
    private final JwtDecoder selfDecoder;
    private final String issuer;
    private final String keyId;
    private final Duration accessTokenTtl;
    private final Duration refreshTokenTtl;

    public TokenService(JwtKeySource keySource,
                        @Value("${app.jwt.issuer:distributed-order-system}") String issuer,
                        @Value("${app.jwt.access-token-minutes:30}") long accessMinutes,
                        @Value("${app.jwt.refresh-token-minutes:1440}") long refreshMinutes) {

        this.encoder = new NimbusJwtEncoder(keySource);
        this.issuer = issuer;
        // Must be the kid advertised in /oauth2/jwks, otherwise a verifier that
        // selects by kid finds no matching key and rejects every token.
        this.keyId = keySource.getKeyId();
        this.accessTokenTtl = Duration.ofMinutes(accessMinutes);
        this.refreshTokenTtl = Duration.ofMinutes(refreshMinutes);
        this.selfDecoder = decoderFor(keySource, issuer);
    }

    private static final SignatureAlgorithm ALGORITHM = SignatureAlgorithm.RS256;

    private static JwtDecoder decoderFor(JwtKeySource keySource, String expectedIssuer) {
        // withPublicKey already returns a decoder, unlike the JWKS-URI builder: the algorithm
        // is pinned here so a token signed with anything else is rejected before parsing.
        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withPublicKey(keySource.getPublicKey())
                .signatureAlgorithm(ALGORITHM)
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(expectedIssuer));
        return decoder;
    }

    private String sign(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(ALGORITHM)
                // The kid must be the one advertised in /oauth2/jwks, or a verifier that
                // selects by kid finds no matching key and rejects every token.
                .keyId(keyId)
                .type("JWT")
                .build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private JwtClaimsSet.Builder baseClaims(UserAccount user, Instant now, Duration ttl) {
        return JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .subject(user.getId().toString())
                .issuer(issuer)
                .audience(List.of(AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plus(ttl));
    }

    public String mintAccessToken(UserAccount user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = baseClaims(user, now, accessTokenTtl)
                .claim("email", user.getEmail())
                .claim("name", user.getFullName())
                .claim("roles", user.getRoles().stream().map(Role::name).collect(Collectors.toList()))
                .claim(CLAIM_TOKEN_TYPE, TYPE_ACCESS)
                .build();
        return sign(claims);
    }

    public String mintRefreshToken(UserAccount user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = baseClaims(user, now, refreshTokenTtl)
                .claim(CLAIM_TOKEN_TYPE, TYPE_REFRESH)
                .build();
        return sign(claims);
    }

    public Map<String, Object> tokenResponse(UserAccount user) {
        Map<String, Object> body = new HashMap<>();
        body.put("accessToken", mintAccessToken(user));
        body.put("refreshToken", mintRefreshToken(user));
        body.put("tokenType", "Bearer");
        body.put("expiresInSeconds", accessTokenTtl.toSeconds());
        body.put("subject", user.getId().toString());
        body.put("email", user.getEmail());
        body.put("roles", user.getRoles().stream().map(Role::name).collect(Collectors.toList()));
        return body;
    }

    /**
     * @return the parsed token, or null when the signature, expiry or issuer is wrong.
     *         Returning null instead of throwing keeps the controller free of
     *         Spring Security exception plumbing for a simple 401.
     */
    public Jwt parse(String token) {
        try {
            return selfDecoder.decode(token);
        } catch (Exception e) {
            return null;
        }
    }

    public boolean isRefreshToken(Jwt jwt) {
        return jwt != null && TYPE_REFRESH.equals(jwt.getClaimAsString(CLAIM_TOKEN_TYPE));
    }

    public boolean isAccessToken(Jwt jwt) {
        return jwt != null && TYPE_ACCESS.equals(jwt.getClaimAsString(CLAIM_TOKEN_TYPE));
    }

    public Duration accessTokenTtl() {
        return accessTokenTtl;
    }

    /** Standard OAuth2 introspection shape, for a resource server that prefers calling us. */
    public Map<String, Object> introspect(Jwt jwt) {
        Object roles = jwt.getClaims().getOrDefault("roles", List.of());
        Map<String, Object> body = new HashMap<>();
        body.put("active", true);
        body.put("sub", String.valueOf(jwt.getSubject()));
        body.put("iss", String.valueOf(jwt.getIssuer()));
        body.put("exp", jwt.getExpiresAt() == null ? 0L : jwt.getExpiresAt().getEpochSecond());
        body.put(CLAIM_TOKEN_TYPE, String.valueOf(jwt.getClaims().get(CLAIM_TOKEN_TYPE)));
        body.put("roles", roles instanceof List<?> l ? l : List.of());
        return body;
    }
}
