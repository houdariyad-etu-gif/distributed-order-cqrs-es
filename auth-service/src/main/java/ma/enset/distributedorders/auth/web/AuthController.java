package ma.enset.distributedorders.auth.web;

import jakarta.validation.Valid;
import ma.enset.distributedorders.auth.domain.UserAccount;
import ma.enset.distributedorders.auth.jwt.TokenService;
import ma.enset.distributedorders.auth.service.UserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;
    private final TokenService tokenService;

    public AuthController(UserService userService, TokenService tokenService) {
        this.userService = userService;
        this.tokenService = tokenService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        Optional<UserAccount> user = userService.authenticate(request.email(), request.password());
        if (user.isEmpty()) {
            // Deliberately vague: the same answer for a wrong email and a wrong password.
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "invalid_grant",
                                 "error_description", "Invalid email or password"));
        }
        return ResponseEntity.ok(tokenService.tokenResponse(user.get()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@Valid @RequestBody RefreshRequest request) {
        Jwt parsed = tokenService.parse(request.refreshToken());
        if (parsed == null) {
            return unauthorized("Invalid or expired refresh token");
        }
        // An access token must not be exchangeable for a fresh one, or the short
        // expiry buys nothing.
        if (!tokenService.isRefreshToken(parsed)) {
            return unauthorized("A refresh token is required");
        }

        Optional<UserAccount> account = userService.findById(parsed.getSubject())
                .filter(user -> user.isEnabled());
        if (account.isEmpty()) {
            return unauthorized("Account no longer exists or is disabled");
        }
        return ResponseEntity.ok(tokenService.tokenResponse(account.get()));
    }

    /**
     * The filter chain already rejected anything unsigned, expired or from another issuer,
     * so a null principal here only happens for a token that is valid but carries no claims
     * this endpoint can report.
     */
    @GetMapping("/me")
    public ResponseEntity<?> me(@AuthenticationPrincipal Jwt jwt) {
        if (jwt == null) {
            return unauthorized("Missing or invalid token");
        }
        return ResponseEntity.ok(Map.of(
                "sub", String.valueOf(jwt.getSubject()),
                "email", jwt.getClaims().getOrDefault("email", ""),
                "name", jwt.getClaims().getOrDefault("name", ""),
                "roles", jwt.getClaims().getOrDefault("roles", List.of()),
                "expiresAt", String.valueOf(jwt.getExpiresAt())));
    }

    @PostMapping("/introspect")
    public ResponseEntity<?> introspect(@RequestBody Map<String, String> body) {
        Jwt jwt = tokenService.parse(body.get("token"));
        if (jwt == null) {
            return ResponseEntity.ok(Map.of("active", false));
        }
        return ResponseEntity.ok(tokenService.introspect(jwt));
    }

    private ResponseEntity<Map<String, String>> unauthorized(String description) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "invalid_grant", "error_description", description));
    }
}
