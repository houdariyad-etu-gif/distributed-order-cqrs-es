package ma.enset.distributedorders.auth.jwt;

import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.proc.SecurityContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Holds the RSA pair used to sign tokens and exposes the public half as a JWK set.
 *
 * <p>Asymmetric on purpose: a shared HMAC secret would have to be copied to the gateway,
 * which means the component that only checks tokens could also create them. Here the
 * gateway gets the public key through {@code /oauth2/jwks} and cannot forge anything.
 */
@Component
public class JwtKeySource implements JWKSource<SecurityContext> {

    private static final Logger log = LoggerFactory.getLogger(JwtKeySource.class);

    private final RSAPublicKey publicKey;
    private final RSAPrivateKey privateKey;
    private final String keyId;
    private final JWKSet publicJwkSet;
    private final JWKSource<SecurityContext> jwkSource;

    public JwtKeySource(
            @Value("${app.jwt.private-key-pem:}") String privateKeyPem,
            @Value("${app.jwt.public-key-pem:}") String publicKeyPem,
            @Value("${app.jwt.key-size:2048}") int keySize) {

        if (hasText(privateKeyPem) && hasText(publicKeyPem)) {
            this.privateKey = (RSAPrivateKey) readPrivateKey(privateKeyPem);
            this.publicKey = (RSAPublicKey) readPublicKey(publicKeyPem);
            log.info("Loaded JWT RSA key pair from configuration");
        } else {
            KeyPair generated = generate(keySize);
            this.privateKey = (RSAPrivateKey) generated.getPrivate();
            this.publicKey = (RSAPublicKey) generated.getPublic();
            log.warn("Generated an EPHEMERAL JWT RSA key pair. Every restart invalidates "
                    + "all tokens and the gateway must be restarted to pick up the new JWKS. "
                    + "Set app.jwt.private-key-pem / app.jwt.public-key-pem to avoid this.");
        }

        this.keyId = UUID.randomUUID().toString();
        RSAKey rsaJwk = new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(keyId)
                .build();
        this.publicJwkSet = new JWKSet(rsaJwk.toPublicJWK());
        this.jwkSource = new ImmutableJWKSet<>(new JWKSet(rsaJwk));
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static KeyPair generate(int size) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(size);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("Unable to generate RSA key pair", e);
        }
    }

    private static java.security.PublicKey readPublicKey(String pem) {
        try {
            byte[] der = Base64.getMimeDecoder().decode(strip(pem));
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("Malformed app.jwt.public-key-pem", e);
        }
    }

    private static java.security.PrivateKey readPrivateKey(String pem) {
        try {
            byte[] der = Base64.getMimeDecoder().decode(strip(pem));
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("Malformed app.jwt.private-key-pem", e);
        }
    }

    private static String strip(String pem) {
        return pem.replaceAll("-----(BEGIN|END)[^-]*-----", "").replaceAll("\\s", "");
    }

    public RSAPublicKey getPublicKey() { return publicKey; }
    public RSAPrivateKey getPrivateKey() { return privateKey; }
    public String getKeyId() { return keyId; }

    /** Only the public half: this is what a JWKS response is allowed to contain. */
    public String toJwksJson() {
        // toString(false) is the "public parts only" serialisation of the JWK set.
        return publicJwkSet.toString(false);
    }

    @Override
    public List<JWK> get(JWKSelector selector, SecurityContext context) throws KeySourceException {
        return jwkSource.get(selector, context);
    }
}
