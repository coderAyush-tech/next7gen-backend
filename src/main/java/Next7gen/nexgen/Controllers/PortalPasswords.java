package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.PortalAccount;
import Next7gen.nexgen.Repositories.PortalAccountRepository;
import Next7gen.nexgen.Services.EmailService;
import Next7gen.nexgen.Services.TokenService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.encrypt.Encryptors;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RestController
@RequestMapping("/api")
public class PortalPasswords {
    private final MongoTemplate mongo;
    private final PortalAccountRepository accounts;
    private final TokenService tokens;
    private final PasswordEncoder passwords;
    private final EmailService email;
    private final TextEncryptor temporary;
    private final SecureRandom random = new SecureRandom();

    public PortalPasswords(MongoTemplate mongo, PortalAccountRepository accounts, TokenService tokens,
                           PasswordEncoder passwords, EmailService email,
                           @Value("${PORTAL_CREDENTIAL_KEY:${jwt.secret}}") String key) {
        this.mongo = mongo;
        this.accounts = accounts;
        this.tokens = tokens;
        this.passwords = passwords;
        this.email = email;
        // Domain-specific salt. The authenticated cipher uses a fresh IV per credential.
        temporary = key.isBlank() ? null : Encryptors.delux(key, "4e6578743747656e2d706f7274616c2d7631");
    }

    String seal(String id, String password) {
        if (temporary == null) throw new IllegalStateException("Portal key unavailable");
        return temporary.encrypt(id + ":" + password);
    }

    private String reveal(PortalAccount account) {
        if (account.temporaryCipher() == null || temporary == null) return "";
        try {
            String value = temporary.decrypt(account.temporaryCipher());
            String prefix = account.id() + ":";
            return value.startsWith(prefix) ? value.substring(prefix.length()) : "";
        } catch (IllegalArgumentException | IllegalStateException e) {
            return "";
        }
    }

    private ResponseEntity<?> denied() {
        return ResponseEntity.status(403).body(Map.of("message", "Access denied. Sign in again."));
    }

    @GetMapping("/admin/{directory:students|teachers}")
    public ResponseEntity<?> directory(@PathVariable String directory,
                                      @RequestHeader(value="Authorization", required=false) String header,
                                      @RequestParam(defaultValue="0") int page,
                                      @RequestParam(defaultValue="") String search) {
        if (tokens.subjectFor(header, "ADMIN") == null) return denied();
        if (page < 0 || page > 100000 || search.length() > 80) return ResponseEntity.badRequest().build();
        boolean teachers = directory.equals("teachers");
        Criteria match = where("accountType").is(teachers ? "TEACHER" : "STUDENT");
        if (!search.isBlank()) {
            String term = java.util.regex.Pattern.quote(search.trim());
            match.orOperator(where("profile.fullName").regex(term, "i"), where("_id").regex(term, "i"));
        }
        Query q = query(match).with(Sort.by("profile.fullName", "_id")).skip(page * 20L).limit(21);
        q.fields().include("_id", "profile.fullName");
        if (teachers) q.fields().include("profile.subjects", "profile.batches");
        else q.fields().include("profile.course", "profile.batch");
        var rows = mongo.find(q, PortalAccount.class);
        var summaries = rows.stream().limit(20).map(a -> Map.of("id", a.id(), "profile", a.profile())).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of(directory, summaries, "hasMore", rows.size() > 20));
    }

    @GetMapping("/admin/{directory:students|teachers}/{id}")
    public ResponseEntity<?> credentials(@RequestHeader(value="Authorization", required=false) String header,
                                         @PathVariable String directory, @PathVariable String id) {
        if (tokens.subjectFor(header, "ADMIN") == null) return denied();
        var a = accounts.findById(id).orElse(null);
        String role = directory.equals("teachers") ? "TEACHER" : "STUDENT";
        if (a == null || !role.equals(a.accountType())) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("credentialId", id, "temporaryPassword", reveal(a)));
    }

    public record Change(@NotBlank @Size(max=128) String currentPassword, @NotBlank @Size(min=10,max=72) String newPassword) {}
    public record Forgot(@NotBlank @Size(max=80) String credentialId) {}
    public record Reset(@NotBlank @Size(max=80) String credentialId, @NotBlank @Pattern(regexp="[0-9]{8}") String code,
                        @NotBlank @Size(min=10,max=72) String newPassword) {}

    @PostMapping("/{type:student|teacher}/change-password")
    public ResponseEntity<?> change(@PathVariable String type,
            @RequestHeader(value="Authorization", required=false) String header, @Valid @RequestBody Change body) {
        String role = type.toUpperCase(Locale.ROOT);
        String id = tokens.subjectFor(header, role);
        if (id == null) return denied();
        var a = accounts.findById(id).orElse(null);
        if (a == null || !role.equals(a.accountType()) || !tokens.matchesRevision(header, a.revision())) return denied();
        if (body.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72 || !passwords.matches(body.currentPassword(), a.passwordHash()))
            return bad("Current password is incorrect.");
        return replace(a, body.newPassword(), where("_id").is(id));
    }

    @PostMapping("/{type:student|teacher}/forgot-password")
    public ResponseEntity<?> forgot(@PathVariable String type, @Valid @RequestBody Forgot body) {
        long now = System.currentTimeMillis();
        Criteria eligible = where("_id").is(body.credentialId()).and("accountType").is(type.toUpperCase(Locale.ROOT))
                .orOperator(where("resetSent").exists(false), where("resetSent").lt(now - 60000));
        String code = String.format(Locale.ROOT, "%08d", random.nextInt(100000000));
        var a = mongo.findAndModify(query(eligible), new Update().set("resetSent", now)
                .set("resetUntil", now + 600000).set("resetHash", passwords.encode(code)).set("resetAttempts", 0),
                PortalAccount.class);
        if (a != null) email.sendResetCode((String) a.profile().get("email"), code);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(Map.of("message", "If the ID is registered, check your email for an 8-digit code."));
    }

    @PostMapping("/{type:student|teacher}/reset-password")
    public ResponseEntity<?> reset(@PathVariable String type, @Valid @RequestBody Reset body) {
        String id = body.credentialId();
        var q = query(where("_id").is(id).and("accountType").is(type.toUpperCase(Locale.ROOT))
                .and("resetUntil").gt(System.currentTimeMillis()).and("resetAttempts").lt(5));
        q.fields().include("resetHash", "passwordHash");
        var before = mongo.findAndModify(q, new Update().inc("resetAttempts", 1),
                org.bson.Document.class, "portal_accounts");
        if (before == null || !passwords.matches(body.code(), before.getString("resetHash")))
            return bad("Invalid or expired code. Request a new code if needed.");
        var a = accounts.findById(id).orElse(null);
        if (a == null || !a.passwordHash().equals(before.getString("passwordHash"))) return denied();
        return replace(a, body.newPassword(), where("_id").is(id).and("resetHash").is(before.getString("resetHash"))
                .and("resetUntil").gt(System.currentTimeMillis()));
    }

    private ResponseEntity<?> replace(PortalAccount a, String password, Criteria match) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) return bad("Use a password of at most 72 bytes.");
        if (passwords.matches(password, a.passwordHash())) return bad("Choose a different password.");
        var update = new Update().set("passwordHash", passwords.encode(password)).set("revision", UUID.randomUUID().toString())
                .unset("temporaryCipher").unset("resetHash").unset("resetUntil").unset("resetAttempts");
        var result = mongo.updateFirst(query(match.and("passwordHash").is(a.passwordHash())), update, PortalAccount.class);
        if (result.getModifiedCount() != 1) return bad("This request has expired. Please start again.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("message", "Password updated. Sign in with your new password."));
    }

    private ResponseEntity<?> bad(String message) {
        return ResponseEntity.badRequest().body(Map.of("message", message));
    }
}
