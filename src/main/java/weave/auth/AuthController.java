package weave.auth;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.Locale;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record Credentials(@NotBlank @Email @Size(max=254) String email,
                              @NotBlank @Size(min=8,max=72) String password) {}
    public record Token(String token,String email,Instant expiresAt) {}

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final JwtEncoder jwt;
    private final Clock clock;

    public AuthController(AccountRepository accounts,PasswordEncoder encoder,JwtEncoder jwt,Clock clock) {
        this.accounts=accounts; this.encoder=encoder; this.jwt=jwt; this.clock=clock;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Token register(@Valid @RequestBody Credentials input) {
        String email=normalize(input.email());
        if (input.password().getBytes(StandardCharsets.UTF_8).length>72)
            throw new IllegalArgumentException("Password exceeds 72 UTF-8 bytes");
        if (accounts.existsById(email))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Account already exists");
        // Native insert avoids JpaRepository.save merging an existing assigned-ID account.
        accounts.insert(email,encoder.encode(input.password()));
        return token(email);
    }

    @PostMapping("/login")
    public Token login(@Valid @RequestBody Credentials input) {
        var account=accounts.findById(normalize(input.email()));
        if (account.isEmpty() || input.password().getBytes(StandardCharsets.UTF_8).length>72
                || !encoder.matches(input.password(),account.get().getPasswordHash()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials");
        return token(account.get().getEmail());
    }

    private Token token(String email) {
        Instant now=clock.instant(), expires=now.plus(Duration.ofHours(1));
        var claims=JwtClaimsSet.builder().subject(email).issuedAt(now).expiresAt(expires).build();
        var encoded=jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims));
        return new Token(encoded.getTokenValue(),email,expires);
    }

    private String normalize(String email) { return email.strip().toLowerCase(Locale.ROOT); }
}
