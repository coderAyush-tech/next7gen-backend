package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.PortalAccount;
import Next7gen.nexgen.Repositories.PortalAccountRepository;
import Next7gen.nexgen.Services.TokenService;
import Next7gen.nexgen.Services.EmailService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class PortalAccountController {
    private final PortalAccountRepository accounts;
    private final TokenService tokens;
    private final PasswordEncoder passwords;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;
    private final PortalPasswords access;
    private final EmailService mail;
    private final MongoTemplate mongo;

    public PortalAccountController(PortalAccountRepository accounts, TokenService tokens, PasswordEncoder passwords,
                                   PortalPasswords access, EmailService mail, MongoTemplate mongo) {
        this.mongo = mongo;
        this.mail = mail;
        this.access = access;
        this.accounts = accounts;
        this.tokens = tokens;
        this.passwords = passwords;
        this.dummyHash = passwords.encode("invalid-account-placeholder");
    }

    public record StudentRequest(@NotBlank String fullName, @NotBlank @Email String email,
                                 @NotBlank String phone, String course, @jakarta.validation.constraints.Size(max=160) @jakarta.validation.constraints.Pattern(regexp="[^\\r\\n]*") String batch,
                                 String enrollmentDate, String address, String notes) {}
    public record TeacherRequest(@NotBlank String fullName, @NotBlank @Email String email,
                                 @NotBlank String phone, Object subjects, String qualification,
                                 String joiningDate, String address, String notes, @jakarta.validation.constraints.Size(max=4000) String batches) {}
    public record StudentLogin(@NotBlank String studentId, @NotBlank String password) {}
    public record TeacherLogin(@NotBlank String teacherId, @NotBlank String password) {}

    @PostMapping("/admin/students")
    public ResponseEntity<?> createStudent(@RequestHeader(value = "Authorization", required = false) String authorization,
                                            @Valid @RequestBody StudentRequest request) {
        return create(authorization, "STUDENT", studentProfile(request));
    }

    private Map<String, Object> studentProfile(StudentRequest request) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("fullName", request.fullName()); profile.put("email", request.email());
        profile.put("phone", request.phone()); profile.put("course", request.course());
        profile.put("batch", request.batch() == null ? null : request.batch().strip()); profile.put("enrollmentDate", request.enrollmentDate());
        profile.put("address", request.address()); profile.put("notes", request.notes());
        return profile;
    }

    @PostMapping("/admin/teachers")
    public ResponseEntity<?> createTeacher(@RequestHeader(value = "Authorization", required = false) String authorization,
                                            @Valid @RequestBody TeacherRequest request) {
        if (!validSubjects(request)) return ResponseEntity.badRequest().body(Map.of("message", "Invalid subjects."));
        return create(authorization, "TEACHER", teacherProfile(request));
    }

    private boolean validSubjects(TeacherRequest request) {
        return request.subjects() == null || request.subjects() instanceof String
                || request.subjects() instanceof java.util.List<?> list && list.stream().allMatch(String.class::isInstance);
    }

    private Map<String, Object> teacherProfile(TeacherRequest request) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("fullName", request.fullName()); profile.put("email", request.email());
        profile.put("phone", request.phone()); profile.put("subjects", request.subjects());
        profile.put("batches", request.batches() == null ? "" : request.batches().strip());
        profile.put("qualification", request.qualification()); profile.put("joiningDate", request.joiningDate());
        profile.put("address", request.address()); profile.put("notes", request.notes());
        return profile;
    }

    @GetMapping("/admin/{directory:students|teachers}/{id}/profile")
    public ResponseEntity<?> adminProfile(@RequestHeader(value="Authorization", required=false) String header,
                                          @PathVariable String directory, @PathVariable String id) {
        if (tokens.subjectFor(header, "ADMIN") == null) return forbidden();
        var account = accounts.findById(id).orElse(null);
        String role = directory.equals("teachers") ? "TEACHER" : "STUDENT";
        if (account == null || !role.equals(account.accountType())) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("profile", account.profile(), "hasTemporaryPassword", account.temporaryCipher() != null));
    }

    @PutMapping("/admin/students/{id}")
    public ResponseEntity<?> updateStudent(@RequestHeader(value="Authorization", required=false) String header,
                                            @PathVariable String id, @Valid @RequestBody StudentRequest request) {
        return update(header, id, "STUDENT", studentProfile(request));
    }

    @PutMapping("/admin/teachers/{id}")
    public ResponseEntity<?> updateTeacher(@RequestHeader(value="Authorization", required=false) String header,
                                            @PathVariable String id, @Valid @RequestBody TeacherRequest request) {
        if (!validSubjects(request)) return ResponseEntity.badRequest().body(Map.of("message", "Invalid subjects."));
        return update(header, id, "TEACHER", teacherProfile(request));
    }

    private ResponseEntity<?> update(String header, String id, String role, Map<String,Object> details) {
        if (tokens.subjectFor(header, "ADMIN") == null) return forbidden();
        var account = accounts.findById(id).orElse(null);
        if (account == null || !role.equals(account.accountType())) return ResponseEntity.notFound().build();
        var changes = new Update();
        details.forEach((key, value) -> changes.set("profile." + key, value));
        boolean emailChanged = !details.get("email").equals(account.profile().get("email"));
        boolean revoked = emailChanged && account.temporaryCipher() != null;
        if (emailChanged) {
            changes.set("revision", java.util.UUID.randomUUID().toString())
                    .unset("resetHash").unset("resetAttempts").unset("resetUntil").unset("resetSent");
            if (revoked) changes.unset("temporaryCipher").set("passwordHash", passwords.encode(randomValue(32)));
        }
        var match = where("_id").is(id).and("accountType").is(role)
                .and("passwordHash").is(account.passwordHash()).and("profile.email").is(account.profile().get("email"));
        if (mongo.updateFirst(query(match), changes, PortalAccount.class).getMatchedCount() == 0)
            return ResponseEntity.status(409).body(Map.of("message", "Account changed. Reopen the profile and try again."));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("temporaryRevoked", revoked));
    }

    @DeleteMapping("/admin/{directory:students|teachers}/{id}")
    public ResponseEntity<?> deleteAccount(@RequestHeader(value="Authorization", required=false) String header,
                                            @PathVariable String directory, @PathVariable String id) {
        if (tokens.subjectFor(header, "ADMIN") == null) return forbidden();
        String role = directory.equals("teachers") ? "TEACHER" : "STUDENT";
        var removed = mongo.remove(query(where("_id").is(id).and("accountType").is(role)), PortalAccount.class);
        if (removed.getDeletedCount() == 1 && role.equals("STUDENT")) {
            mongo.remove(query(where("student").is(id)), ClassroomController.ITEMS);
        }
        return removed.getDeletedCount() == 1 ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    private ResponseEntity<?> create(String authorization, String type, Map<String, Object> profile) {
        if (tokens.subjectFor(authorization, "ADMIN") == null) return forbidden();
        String password = randomValue(24);
        String hash = passwords.encode(password);
        for (int attempt = 0; attempt < 5; attempt++) {
            String id = ("STUDENT".equals(type) ? "STU-" : "TCH-") + randomValue(16);
            try {
                accounts.insert(new PortalAccount(id, type, hash, profile,
                        access.seal(id, password), null));
            } catch (DuplicateKeyException ignored) {
                continue;
            }
            // An email failure must never cause a second insert or lose the issued credentials.
            boolean sent;
            try {
                sent = mail.sendPortalCredentials((String) profile.get("email"), type, id, password);
            } catch (RuntimeException failed) {
                org.slf4j.LoggerFactory.getLogger(PortalAccountController.class)
                        .warn("Portal credential email failed: {}", failed.getClass().getSimpleName());
                sent = false;
            }
            return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                    .body(Map.of("credentialId", id, "temporaryPassword", password, "emailSent", sent));
        }
        throw new IllegalStateException("Could not allocate a unique account ID");
    }

    @PostMapping("/student/login")
    public ResponseEntity<?> studentLogin(@Valid @RequestBody StudentLogin login) {
        return login(login.studentId(), login.password(), "STUDENT");
    }

    @PostMapping("/teacher/login")
    public ResponseEntity<?> teacherLogin(@Valid @RequestBody TeacherLogin login) {
        return login(login.teacherId(), login.password(), "TEACHER");
    }

    private ResponseEntity<?> login(String id, String password, String type) {
        PortalAccount account = accounts.findById(id).orElse(null);
        boolean valid = password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72
                && passwords.matches(password, account == null ? dummyHash : account.passwordHash());
        if (account == null || !type.equals(account.accountType()) || !valid) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Invalid credentials"));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("token", tokens.issue(account.id(), type, account.revision()), "tokenType", "Bearer"));
    }

    @GetMapping("/student/me")
    public ResponseEntity<?> studentProfile(@RequestHeader(value = "Authorization", required = false) String authorization) {
        return profile(authorization, "STUDENT", "studentId");
    }

    @GetMapping("/teacher/me")
    public ResponseEntity<?> teacherProfile(@RequestHeader(value = "Authorization", required = false) String authorization) {
        return profile(authorization, "TEACHER", "teacherId");
    }

    private ResponseEntity<?> profile(String authorization, String type, String idField) {
        String id = tokens.subjectFor(authorization, type);
        if (id == null) return forbidden();
        PortalAccount account = accounts.findById(id).orElse(null);
        if (account == null || !type.equals(account.accountType())
                || !tokens.matchesRevision(authorization, account.revision())) return forbidden();
        Map<String, Object> result = new LinkedHashMap<>(account.profile());
        result.put(idField, account.id());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    private String randomValue(int bytes) {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    private ResponseEntity<?> forbidden() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Forbidden"));
    }
}
