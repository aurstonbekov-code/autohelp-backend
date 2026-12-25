package kg.autohelp;

import java.time.Instant;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;

/** TEST ONLY: hands out a token for any user. Exists only when DEV_TOKENS=true. */
@RestController
@ConditionalOnProperty(name = "app.dev-tokens", havingValue = "true")
public class DevTokenController {
    private final JwtEncoder encoder;

    DevTokenController(JwtEncoder encoder) { this.encoder = encoder; }

    public record Token(String token) {}

    @PostMapping("/dev/token")
    Token token(@RequestParam String user, @RequestParam String role) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user).claim("role", role)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(8 * 3600))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return new Token(encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue());
    }
}
