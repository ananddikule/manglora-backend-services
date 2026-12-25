package com.janmeterai.service.mangalora_services.auth;

import com.janmeterai.service.mangalora_services.model.Account;
import com.janmeterai.service.mangalora_services.model.Grant;
import com.janmeterai.service.mangalora_services.model.Login;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.service.DeviceSessions;
import com.janmeterai.service.shared.UserEntity;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jwt.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.security.SecureRandom;
import java.text.ParseException;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public final class JwtAccess {
    private static final String ISSUER = "manglora-service";
    private static final String AUDIENCE = "manglora-android";
    private final byte[] secret;
    private final UserRepository users;
    private final DeviceSessions sessions;

    JwtAccess(@Value("${MANGLORA_JWT_SECRET:}") String encoded, UserRepository users, DeviceSessions sessions) {
        this.sessions = sessions;
        this.users = users;
        if (encoded.isBlank()) {
            secret = new byte[32];
            new SecureRandom().nextBytes(secret);
        } else {
            secret = Base64.getDecoder().decode(encoded);
            if (secret.length < 32) throw new IllegalArgumentException("JWT key requires at least 32 bytes");
        }
    }

    public Login issue(Grant grant) throws JOSEException {
        UserEntity user=grant.user();
        Instant now = Instant.now();
        long expires = Math.min(now.getEpochSecond() + 900,grant.expiry().getEpochSecond());
        var claims = new JWTClaimsSet.Builder().subject(user.getId().toString())
                .jwtID(UUID.randomUUID().toString()).issuer(ISSUER).audience(AUDIENCE)
                .issueTime(Date.from(now)).expirationTime(Date.from(Instant.ofEpochSecond(expires)))
                .claim("sid",grant.id().toString()).claim("role", user.getRole().name()).claim("ver", user.getAuthVersion()).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secret));
        return new Login(jwt.serialize(), expires, grant.refreshToken(), grant.expiry().getEpochSecond(), Account.of(user));
    }

    private UserEntity verify(String token,HttpServletRequest request) throws ParseException, JOSEException {
        var jwt = SignedJWT.parse(token);
        if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new MACVerifier(secret))) return null;
        var claims = jwt.getJWTClaimsSet();
        if (!ISSUER.equals(claims.getIssuer()) || !claims.getAudience().contains(AUDIENCE)
                || claims.getExpirationTime() == null || !claims.getExpirationTime().after(new Date())) return null;
        if(claims.getStringClaim("sid")==null)return null;
        UUID id=UUID.fromString(claims.getStringClaim("sid"));
        request.setAttribute("sessionId",id);
        return users.findById(UUID.fromString(claims.getSubject())).filter(UserEntity::isActive).filter(user->sessions.live(id,user))
                .filter(u -> u.getRole().name().equals(claims.getClaim("role")))
                .filter(u -> Long.valueOf(u.getAuthVersion()).equals(claims.getClaim("ver"))).orElse(null);
    }

    OncePerRequestFilter filter() {
        return new OncePerRequestFilter() {
            @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                    FilterChain chain) throws IOException, ServletException {
                String header = request.getHeader("Authorization");
                if (header != null && header.startsWith("Bearer ")) {
                    UserEntity user;
                    try { user = verify(header.substring(7),request); }
                    catch (ParseException | JOSEException | IllegalArgumentException ex) { user = null; }
                    if (user == null) { response.setStatus(401); return; }
                    var authority = new SimpleGrantedAuthority("ROLE_" + user.getRole().name());
                    SecurityContextHolder.getContext().setAuthentication(
                            UsernamePasswordAuthenticationToken.authenticated(user, null, List.of(authority)));
                }
                chain.doFilter(request, response);
            }
        };
    }
}
