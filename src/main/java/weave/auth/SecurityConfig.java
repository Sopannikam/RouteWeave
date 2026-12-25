package weave.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.util.List;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean SecretKey signingKey(@Value("${routeweave.jwt-secret:}") String configured,
            @Value("${routeweave.security.production:false}") boolean production) {
        byte[] key=configured.getBytes(StandardCharsets.UTF_8);
        if (key.length==0 && production) throw new IllegalArgumentException("A shared JWT secret is required in production");
        if (key.length==0) {
            key=new byte[32];
            new SecureRandom().nextBytes(key); // local-only; tokens expire on restart
        }
        if (key.length<32) throw new IllegalArgumentException("ROUTEWEAVE_JWT_SECRET must be at least 32 bytes");
        return new SecretKeySpec(key,"HmacSHA256");
    }

    @Bean JwtEncoder jwtEncoder(SecretKey key) { return new NimbusJwtEncoder(new ImmutableSecret<>(key)); }
    @Bean JwtDecoder jwtDecoder(SecretKey key) {
        return NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }

    private JwtAuthenticationConverter converter() {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> List.of(new SimpleGrantedAuthority(
                "ROLE_"+switch (String.valueOf(jwt.getClaimAsString("role"))) { case "ADMIN" -> "ADMIN"; case "OPERATOR" -> "OPERATOR"; default -> "USER"; })));
        return converter;
    }

    @Bean SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http.csrf(c -> c.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/","/index.html","/app.js","/styles.css","/favicon.ico","/assets/**","/error","/swagger-ui.html","/swagger-ui/**","/v3/api-docs/**").permitAll()
                .requestMatchers(HttpMethod.POST,"/api/auth/register","/api/auth/login","/api/auth/refresh","/api/auth/logout","/api/assistant","/api/assistant/stream").permitAll()
                .requestMatchers(HttpMethod.GET,"/api/cities","/api/routes","/actuator/health").permitAll()
                .requestMatchers("/actuator/**","/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/operator/**").hasAnyRole("OPERATOR","ADMIN")
                .anyRequest().authenticated())
            .oauth2ResourceServer(s -> s.jwt(j -> j.jwtAuthenticationConverter(converter()))).build();
    }
}
