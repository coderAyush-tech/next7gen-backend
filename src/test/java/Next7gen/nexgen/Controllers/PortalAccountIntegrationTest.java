package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.PortalAccount;
import Next7gen.nexgen.Repositories.PortalAccountRepository;
import Next7gen.nexgen.Services.TokenService;
import com.jayway.jsonpath.JsonPath;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"jwt.secret=dGVzdC1qd3Qtc2VjcmV0LXN1ZmZpY2llbnRseS1sb25n", "admin.master.username=admin", "admin.master.password=test-admin-password", "spring.mongodb.uri=mongodb://localhost:27017/test"})
@AutoConfigureMockMvc
class PortalAccountIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired TokenService tokens;
    @Autowired PasswordEncoder encoder;
    @Autowired org.springframework.data.mongodb.core.convert.MappingMongoConverter converter;
    @MockitoBean PortalAccountRepository accounts;
    @MockitoBean Next7gen.nexgen.Services.EmailService mail;
    @MockitoBean Next7gen.nexgen.Repositories.AdminRepository admins;
    private final Map<String, PortalAccount> stored = new ConcurrentHashMap<>();
    private String admin;

    private static final String STUDENT = """
        {"fullName":"Test Student","email":"student@example.com","phone":"1234567890", "course":"Java", "batch":"A", "enrollmentDate":"2026-01-01", "address":"Test address", "notes":"Student notes"}
        """;
    private static final String TEACHER = """
        {"fullName":"Test Teacher","email":"teacher@example.com","phone":"1234567890", "subjects":["Java","Math"], "qualification":"MSc", "joiningDate":"2026-02-01", "address":"Test address", "notes":"Teacher notes"}
        """;

    @BeforeEach
    void setup() {
        stored.clear();
        admin = "Bearer " + tokens.issue("admin", "ADMIN");
        when(accounts.insert(any(PortalAccount.class))).thenAnswer(call -> {
            PortalAccount account = call.getArgument(0);
            stored.put(account.id(), account);
            return account;
        });
        when(accounts.findById(anyString())).thenAnswer(call -> Optional.ofNullable(stored.get(call.getArgument(0))));
    }

    private Map<String, Object> create(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$");
    }

    private String login(String path, String idKey, Map<String, Object> credentials) throws Exception {
        String body = "{\"" + idKey + "\":\"" + credentials.get("credentialId") + "\",\"password\":\"" + credentials.get("temporaryPassword") + "\"}";
        MvcResult result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer")).andReturn();
        return "Bearer " + JsonPath.read(result.getResponse().getContentAsString(), "$.token");
    }

    @Test
    void emailsTheExactCredentialsToEachRegisteredAddress() throws Exception {
        when(mail.sendPortalCredentials(anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        for (String role : java.util.List.of("student", "teacher")) {
            var result = create("/api/admin/" + role + "s", role.equals("student") ? STUDENT : TEACHER);
            assertEquals(true, result.get("emailSent"));
            org.mockito.Mockito.verify(mail).sendPortalCredentials(role + "@example.com", role.toUpperCase(java.util.Locale.ROOT),
                    (String) result.get("credentialId"), (String) result.get("temporaryPassword"));
        }
        org.mockito.Mockito.verifyNoMoreInteractions(mail);
    }

    @Test
    void keepsOneWorkingAccountWhenSendingFails() throws Exception {
        when(mail.sendPortalCredentials(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new IllegalStateException("offline"));
        var result = create("/api/admin/teachers", TEACHER);
        assertEquals(false, result.get("emailSent"));
        assertEquals(1, stored.size());
        login("/api/teacher/login", "teacherId", result);
    }

    @Test
    void createsUniqueCredentialsAndProtectsPasswords() throws Exception {
        Map<String, Object> student = create("/api/admin/students", STUDENT);
        Map<String, Object> second = create("/api/admin/students", STUDENT);
        Map<String, Object> teacher = create("/api/admin/teachers", TEACHER);
        assertEquals(3, student.size());
        assertEquals(3, teacher.size());
        assertNotEquals(student.get("credentialId"), second.get("credentialId"));
        assertNotEquals(student.get("temporaryPassword"), second.get("temporaryPassword"));
        PortalAccount saved = stored.get(student.get("credentialId"));
        assertNotEquals(student.get("temporaryPassword"), saved.passwordHash());
        assertTrue(encoder.matches((String) student.get("temporaryPassword"), saved.passwordHash()));
    }

    @Test
    void loginAndProfilesEnforceIdentityAndRoles() throws Exception {
        Map<String, Object> student = create("/api/admin/students", STUDENT);
        Map<String, Object> otherStudent = create("/api/admin/students", STUDENT.replace("Test Student", "Other Student"));
        Map<String, Object> teacher = create("/api/admin/teachers", TEACHER);
        String studentToken = login("/api/student/login", "studentId", student);
        String otherStudentToken = login("/api/student/login", "studentId", otherStudent);
        String teacherToken = login("/api/teacher/login", "teacherId", teacher);
        mvc.perform(get("/api/student/me").header("Authorization", studentToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.studentId").value(student.get("credentialId")))
                .andExpect(jsonPath("$.fullName").value("Test Student"))
                .andExpect(jsonPath("$.notes").value("Student notes")).andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(get("/api/student/me").param("studentId", (String) otherStudent.get("credentialId"))
                        .header("Authorization", studentToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.studentId").value(student.get("credentialId")));
        mvc.perform(get("/api/student/me").header("Authorization", otherStudentToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Other Student"));
        mvc.perform(get("/api/teacher/me").header("Authorization", teacherToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.teacherId").value(teacher.get("credentialId")))
                .andExpect(jsonPath("$.subjects[0]").value("Java"));
        mvc.perform(get("/api/teacher/me").header("Authorization", studentToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/me").header("Authorization", teacherToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/me")).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/students").header("Authorization", studentToken)
                .contentType(MediaType.APPLICATION_JSON).content(STUDENT)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/courses").header("Authorization", teacherToken)
                .contentType(MediaType.APPLICATION_JSON).content("{}")) .andExpect(status().isForbidden());
        mvc.perform(get("/api/admissions").header("Authorization", studentToken)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/student/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"studentId\":\"" + student.get("credentialId") + "\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/teacher/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"teacherId\":\"" + student.get("credentialId") + "\",\"password\":\"" + student.get("temporaryPassword") + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void retriesIdCollisionsAgainstDatabaseUniqueIndex() throws Exception {
        doThrow(new DuplicateKeyException("duplicate"))
                .doAnswer(call -> {
                    PortalAccount account = call.getArgument(0);
                    stored.put(account.id(), account);
                    return account;
                }).when(accounts).insert(any(PortalAccount.class));
        Map<String, Object> result = create("/api/admin/students", STUDENT);
        assertTrue(stored.containsKey(result.get("credentialId")));
        verify(accounts, times(2)).insert(any(PortalAccount.class));
    }

    @Test
    void rejectsExpiredAndNonAdminTokens() throws Exception {
        String deletedAdmin = "Bearer " + tokens.issue("removed-admin", "ADMIN");
        mvc.perform(post("/api/admin/students").header("Authorization", deletedAdmin)
                .contentType(MediaType.APPLICATION_JSON).content(STUDENT)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/me").header("Authorization", "Bearer malformed"))
                .andExpect(status().isForbidden());
        String expired = Jwts.builder().setSubject("STU-expired").claim("accountType", "STUDENT")
                .setExpiration(new java.util.Date(System.currentTimeMillis() - 60_000))
                .signWith(SignatureAlgorithm.HS256, "dGVzdC1qd3Qtc2VjcmV0LXN1ZmZpY2llbnRseS1sb25n").compact();
        mvc.perform(get("/api/student/me").header("Authorization", "Bearer " + expired))
                .andExpect(status().isForbidden());
    }

    @Test
    void creationRequiresAnAdminToken() throws Exception {
        mvc.perform(post("/api/admin/students").contentType(MediaType.APPLICATION_JSON).content(STUDENT))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/teachers").header("Authorization", "Bearer invalid")
                .contentType(MediaType.APPLICATION_JSON).content(TEACHER)).andExpect(status().isForbidden());
        verify(accounts, never()).insert(any(PortalAccount.class));
    }

    @Test
    void actualAdminLoginIssuesTokenUsableForCreation() throws Exception {
        MvcResult login = mvc.perform(post("/api/admin/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"password\":\"test-admin-password\"}"))
                .andExpect(status().isOk()).andReturn();
        String adminToken = JsonPath.read(login.getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/admin/students").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(STUDENT)).andExpect(status().isCreated());
    }

    @Test
    void legacyAdminTokensRemainCompatibleButCannotImpersonateRemovedAdmins() throws Exception {
        String legacyMaster = Jwts.builder().setSubject("admin")
                .setExpiration(new java.util.Date(System.currentTimeMillis() + 60_000))
                .signWith(SignatureAlgorithm.HS256, "dGVzdC1qd3Qtc2VjcmV0LXN1ZmZpY2llbnRseS1sb25n").compact();
        mvc.perform(post("/api/admin/students").header("Authorization", "Bearer " + legacyMaster)
                .contentType(MediaType.APPLICATION_JSON).content(STUDENT)).andExpect(status().isCreated());
        String removed = Jwts.builder().setSubject("removed-admin")
                .setExpiration(new java.util.Date(System.currentTimeMillis() + 60_000))
                .signWith(SignatureAlgorithm.HS256, "dGVzdC1qd3Qtc2VjcmV0LXN1ZmZpY2llbnRseS1sb25n").compact();
        mvc.perform(post("/api/admin/students").header("Authorization", "Bearer " + removed)
                .contentType(MediaType.APPLICATION_JSON).content(STUDENT)).andExpect(status().isForbidden());
    }

    @Test
    void mongodbMappingPreservesAccountProfileAndHash() {
        Map<String, Object> profile = new java.util.LinkedHashMap<>();
        profile.put("fullName", "Example");
        profile.put("subjects", java.util.List.of("Math", "Java"));
        profile.put("notes", null);
        PortalAccount original = new PortalAccount("TCH-example", "TEACHER", "hash", profile);
        org.bson.Document document = new org.bson.Document();
        converter.write(original, document);
        PortalAccount restored = converter.read(PortalAccount.class, document);
        assertEquals(original, restored);
    }

    @Test
    void preflightAllowsBothFrontendOrigins() throws Exception {
        for (String origin : new String[]{"http://localhost:5173", "https://nexts7ge.netlify.app"}) {
            mvc.perform(options("/api/admin/students").header("Origin", origin)
                            .header("Access-Control-Request-Method", "POST")
                            .header("Access-Control-Request-Headers", "authorization,content-type"))
                    .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", origin))
                    .andExpect(header().exists("Access-Control-Allow-Headers"));
        }
    }
}
