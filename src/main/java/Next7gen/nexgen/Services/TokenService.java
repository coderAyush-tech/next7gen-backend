package Next7gen.nexgen.Services;

import Next7gen.nexgen.Repositories.AdminRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.Date;

@Service
public class TokenService {
    private final String secret;
    private final long expiration;
    private final String masterUsername;
    private final AdminRepository admins;

    public TokenService(@Value("${jwt.secret}") String secret,
                        @Value("${jwt.expiration}") long expiration,
                        @Value("${admin.master.username}") String masterUsername,
                        AdminRepository admins) {
        this.secret = secret;
        this.expiration = expiration;
        this.masterUsername = masterUsername;
        this.admins = admins;
    }

    public String issue(String subject, String accountType) {
        return issue(subject, accountType, null);
    }

    public String issue(String subject, String accountType, String revision) {
        if (secret == null || secret.isBlank()) throw new IllegalStateException("JWT secret is not configured");
        long now = System.currentTimeMillis();
        return Jwts.builder().setSubject(subject).claim("accountType", accountType)
                .setId(revision).setIssuedAt(new Date(now)).setExpiration(new Date(now + expiration))
                .signWith(SignatureAlgorithm.HS256, secret).compact();
    }

    public boolean matchesRevision(String header, String revision) {
        try {
            var claims = Jwts.parser().setSigningKey(secret).parseClaimsJws(header.substring(7)).getBody();
            return java.util.Objects.equals(revision, claims.getId());
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public String subjectFor(String header, String expectedType) {
        if (secret == null || secret.isBlank() || header == null || !header.startsWith("Bearer ")) return null;
        try {
            Claims claims = Jwts.parser().setSigningKey(secret).parseClaimsJws(header.substring(7)).getBody();
            if (claims.getExpiration() == null || claims.getSubject() == null || claims.getSubject().isBlank()) return null;
            String type = claims.get("accountType", String.class);
            if ("ADMIN".equals(expectedType)) {
                // Legacy admin tokens have no accountType. Check both old and new
                // tokens against existing admins so deleted admins lose access.
                if ((type == null || "ADMIN".equals(type))
                        && (masterUsername.equals(claims.getSubject()) || admins.findByUsername(claims.getSubject()) != null)) {
                    return claims.getSubject();
                }
            } else if (expectedType.equals(type)) {
                return claims.getSubject();
            }
        } catch (RuntimeException ignored) {
            // Invalid or expired tokens are authentication failures.
        }
        return null;
    }
}
