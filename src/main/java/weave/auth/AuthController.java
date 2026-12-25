package weave.auth;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.Locale;
import java.util.Base64;
import java.security.*;
import java.sql.Timestamp;
import java.util.HexFormat;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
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
    public record Token(String token,String email,Instant expiresAt,String refreshToken) {}
    public record Refresh(@NotBlank @Size(max=200) String refreshToken) {}

    private static final org.slf4j.Logger AUDIT=org.slf4j.LoggerFactory.getLogger("weave.auth.audit");
    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final JwtEncoder jwt;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    public AuthController(AccountRepository accounts,PasswordEncoder encoder,JwtEncoder jwt,Clock clock,JdbcTemplate jdbc) {
        this.accounts=accounts; this.encoder=encoder; this.jwt=jwt; this.clock=clock; this.jdbc=jdbc;
    }

    @PostMapping("/register")
    @Transactional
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
    @Transactional
    public Token login(@Valid @RequestBody Credentials input) {
        var account=accounts.findById(normalize(input.email()));
        if (account.isEmpty() || input.password().getBytes(StandardCharsets.UTF_8).length>72
                || !encoder.matches(input.password(),account.get().getPasswordHash()))
            { AUDIT.info("login outcome=DENIED"); throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials"); }
        AUDIT.info("login outcome=SUCCESS");
        return token(account.get().getEmail());
    }

    @PostMapping("/refresh")
    @Transactional
    public Token refresh(@Valid @RequestBody Refresh input) {
        var owners=jdbc.queryForList("delete from refresh_token where token_hash=? and expires_at > ? returning owner_email",
                String.class,hash(input.refreshToken()),Timestamp.from(clock.instant()));
        if (owners.isEmpty()) { AUDIT.info("refresh outcome=DENIED"); throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid refresh token"); }
        AUDIT.info("refresh outcome=SUCCESS");
        return token(owners.getFirst());
    }

    @PostMapping("/logout")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody Refresh input) {
        jdbc.update("delete from refresh_token where token_hash=?",hash(input.refreshToken()));
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private Token token(String email) {
        Instant now=clock.instant(), expires=now.plus(Duration.ofMinutes(15));
        var claims=JwtClaimsSet.builder().subject(email).issuedAt(now).expiresAt(expires)
                .claim("role",jdbc.queryForObject("select role from account where email=?",String.class,email)).build();
        var encoded=jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims));
        byte[] bytes=new byte[32]; random.nextBytes(bytes);
        String refresh=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("insert into refresh_token(token_hash,owner_email,expires_at) values(?,?,?)",
                hash(refresh),email,Timestamp.from(now.plus(Duration.ofDays(7))));
        return new Token(encoded.getTokenValue(),email,expires,refresh);
    }

    private String normalize(String email) { return email.strip().toLowerCase(Locale.ROOT); }
}
