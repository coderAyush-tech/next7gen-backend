package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.PortalAccount;
import Next7gen.nexgen.Repositories.PortalAccountRepository;
import Next7gen.nexgen.Services.TokenService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Opt-in test: run only against a newly started, isolated local MongoDB. */
@EnabledIfEnvironmentVariable(named = "PORTAL_MONGO_TEST_URI", matches = "mongodb://127\\.0\\.0\\.1:[0-9]+/portal_test")
@SpringBootTest(properties = {"jwt.secret=dGVzdC1qd3Qtc2VjcmV0LXN1ZmZpY2llbnRseS1sb25n", "admin.master.username=admin", "spring.mongodb.database=portal_test"})
@AutoConfigureMockMvc
class PortalMongoIntegrationTest {
    @DynamicPropertySource
    static void mongo(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> System.getenv("PORTAL_MONGO_TEST_URI"));
    }

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    Next7gen.nexgen.Services.EmailService mail;
    @Autowired MockMvc mvc;
    @Autowired TokenService tokens;
    @Autowired PortalAccountRepository accounts;
    @Autowired PasswordEncoder passwords;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"student","teacher"})
    void editAndDeleteAreAdminOnlyAndIsolatedByRole(String type) throws Exception {
        String admin = "Bearer " + tokens.issue("admin", "ADMIN");
        String path = "/api/admin/" + type + "s";
        String other = type.equals("student") ? "teachers" : "students";
        String data = """
                {"fullName":"Before","email":"old@example.com","phone":"9876543210","course":"Java","subjects":"Java"}
                """;
        var created = mvc.perform(post(path).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(data)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.credentialId");
        String password = JsonPath.read(created, "$.temporaryPassword");
        String item = path + "/" + id;
        String session = "Bearer " + tokens.issue(id, type.toUpperCase(java.util.Locale.ROOT));
        mvc.perform(get(item + "/profile").header("Authorization", session)).andExpect(status().isForbidden());
        mvc.perform(get(item + "/profile").header("Authorization", admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.fullName").value("Before"))
                .andExpect(jsonPath("$.temporaryPassword").doesNotExist()).andExpect(jsonPath("$.passwordHash").doesNotExist());
        String edited = data.replace("Before","After").replace("Java","Math");
        mvc.perform(put(item).header("Authorization", session).contentType(MediaType.APPLICATION_JSON).content(edited))
                .andExpect(status().isForbidden());
        mvc.perform(put(item).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(edited.replace("old@example.com","invalid"))).andExpect(status().isBadRequest());
        mvc.perform(delete(item).header("Authorization", session)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/" + other + "/" + id).header("Authorization", admin)).andExpect(status().isNotFound());
        mvc.perform(put(item).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(edited))
                .andExpect(status().isOk()).andExpect(jsonPath("$.temporaryRevoked").value(false));
        mvc.perform(get("/api/" + type + "/me").header("Authorization",session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("After"))
                .andExpect(jsonPath(type.equals("student") ? "$.course" : "$.subjects").value("Math"));
        assertTrue(passwords.matches(password, accounts.findById(id).orElseThrow().passwordHash()));
        String forgot = new tools.jackson.databind.json.JsonMapper().writeValueAsString(java.util.Map.of("credentialId",id));
        String endpoint = "/api/" + type + "/forgot-password";
        mvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON).content(forgot)).andExpect(status().isAccepted());
        mvc.perform(put(item).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(edited.replace("old@example.com","new@example.com"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.temporaryRevoked").value(true));
        var updated = accounts.findById(id).orElseThrow();
        assertFalse(passwords.matches(password, updated.passwordHash()));
        assertNull(updated.temporaryCipher());
        mvc.perform(get("/api/" + type + "/me").header("Authorization",session)).andExpect(status().isForbidden());
        mvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON).content(forgot)).andExpect(status().isAccepted());
        org.mockito.Mockito.verify(mail).sendResetCode(org.mockito.ArgumentMatchers.eq("new@example.com"),
                org.mockito.ArgumentMatchers.anyString());
        String current = "Bearer " + tokens.issue(id, updated.accountType(), updated.revision());
        mvc.perform(get("/api/" + type + "/me").header("Authorization",current)).andExpect(status().isOk());
        mvc.perform(delete(item).header("Authorization",admin)).andExpect(status().isNoContent());
        assertTrue(accounts.findById(id).isEmpty());
        mvc.perform(get("/api/" + type + "/me").header("Authorization",current)).andExpect(status().isForbidden());
        mvc.perform(delete(item).header("Authorization",admin)).andExpect(status().isNotFound());
    }

    @Test
    void persistsHashedCredentialsAndAuthenticatesThroughRealMongo() throws Exception {
        String admin = "Bearer " + tokens.issue("admin", "ADMIN");
        String student = "{\"fullName\":\"Mongo Test Student\",\"email\":\"student@example.com\",\"phone\":\"1234567890\",\"course\":\"Java\",\"batch\":\"A\"}";
        MvcResult created = mvc.perform(post("/api/admin/students").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(student))
                .andExpect(status().isCreated()).andReturn();
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.credentialId");
        String password = JsonPath.read(created.getResponse().getContentAsString(), "$.temporaryPassword");
        PortalAccount persisted = accounts.findById(id).orElseThrow();
        assertNotEquals(password, persisted.passwordHash());
        assertTrue(passwords.matches(password, persisted.passwordHash()));
        assertThrows(DuplicateKeyException.class, () -> accounts.insert(persisted));

        String body = "{\"studentId\":\"" + id + "\",\"password\":\"" + password + "\"}";
        MvcResult login = mvc.perform(post("/api/student/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        String token = JsonPath.read(login.getResponse().getContentAsString(), "$.token");
        mvc.perform(get("/api/student/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.studentId").value(id))
                .andExpect(jsonPath("$.fullName").value("Mongo Test Student"));
        mvc.perform(get("/api/teacher/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/admin/students").header("Authorization", admin).param("search", "Mongo Test"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.students[0].profile.fullName").value("Mongo Test Student"))
                .andExpect(jsonPath("$.students[0].temporaryPassword").doesNotExist());
        mvc.perform(get("/api/admin/students/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/students/" + id).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.temporaryPassword").value(password));
        String change = "{\"currentPassword\":\"" + password + "\",\"newPassword\":\"different-pass-1\"}";
        mvc.perform(post("/api/student/change-password").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(change)).andExpect(status().isOk());
        mvc.perform(get("/api/student/me").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/students/" + id).header("Authorization", admin))
                .andExpect(jsonPath("$.temporaryPassword").value(""));
        mvc.perform(post("/api/student/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        String forgot = "{\"credentialId\":\"" + id + "\"}";
        for (int i=0; i<2; i++) mvc.perform(post("/api/student/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content(forgot)).andExpect(status().isAccepted());
        var code = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(mail).sendResetCode(org.mockito.ArgumentMatchers.eq("student@example.com"), code.capture());
        String reset = "{\"credentialId\":\"" + id + "\",\"code\":\"" + code.getValue() + "\",\"newPassword\":\"after-reset-123\"}";
        mvc.perform(post("/api/student/reset-password").contentType(MediaType.APPLICATION_JSON).content(reset))
                .andExpect(status().isOk());
        mvc.perform(post("/api/student/reset-password").contentType(MediaType.APPLICATION_JSON).content(reset))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/student/login").contentType(MediaType.APPLICATION_JSON).content(body.replace(password,"after-reset-123")))
                .andExpect(status().isOk());

        String teacher = "{\"fullName\":\"Mongo Test Teacher\",\"email\":\"teacher@example.com\",\"phone\":\"1234567890\",\"subjects\":[\"Java\",\"Math\"]}";
        MvcResult teacherCreated = mvc.perform(post("/api/admin/teachers").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(teacher))
                .andExpect(status().isCreated()).andReturn();
        String teacherId = JsonPath.read(teacherCreated.getResponse().getContentAsString(), "$.credentialId");
        String teacherPassword = JsonPath.read(teacherCreated.getResponse().getContentAsString(), "$.temporaryPassword");
        assertTrue(passwords.matches(teacherPassword, accounts.findById(teacherId).orElseThrow().passwordHash()));
        String teacherLogin = "{\"teacherId\":\"" + teacherId + "\",\"password\":\"" + teacherPassword + "\"}";
        MvcResult teacherSession = mvc.perform(post("/api/teacher/login").contentType(MediaType.APPLICATION_JSON).content(teacherLogin))
                .andExpect(status().isOk()).andReturn();
        String teacherToken = JsonPath.read(teacherSession.getResponse().getContentAsString(), "$.token");
        mvc.perform(get("/api/teacher/me").header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.teacherId").value(teacherId))
                .andExpect(jsonPath("$.subjects[1]").value("Math"));
        mvc.perform(get("/api/admin/students/" + teacherId).header("Authorization", admin))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/teachers").header("Authorization", admin).param("search", "mongo test"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.teachers.length()").value(1))
                .andExpect(jsonPath("$.teachers[0].id").value(teacherId))
                .andExpect(jsonPath("$.teachers[0].profile.fullName").value("Mongo Test Teacher"))
                .andExpect(jsonPath("$.teachers[0].profile.subjects[0]").value("Java"))
                .andExpect(jsonPath("$.teachers[0].temporaryCipher").doesNotExist())
                .andExpect(jsonPath("$.teachers[0].temporaryPassword").doesNotExist());
        mvc.perform(get("/api/admin/teachers/" + id).header("Authorization", admin))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/teachers").header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/teachers/" + teacherId).header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/teachers/" + teacherId).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.credentialId").value(teacherId))
                .andExpect(jsonPath("$.temporaryPassword").value(teacherPassword))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control", "no-store"));
        String teacherChange = change.replace(password, teacherPassword);
        mvc.perform(post("/api/teacher/change-password").header("Authorization", "Bearer " + teacherToken)
                .contentType(MediaType.APPLICATION_JSON).content(teacherChange)).andExpect(status().isOk());
        assertNull(accounts.findById(teacherId).orElseThrow().temporaryCipher());
        mvc.perform(get("/api/admin/teachers/" + teacherId).header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.temporaryPassword").value(""));
        mvc.perform(get("/api/teacher/me").header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/student/me").header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());
    }
}
