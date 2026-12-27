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

    @Autowired MockMvc mvc;
    @Autowired TokenService tokens;
    @Autowired PortalAccountRepository accounts;
    @Autowired PasswordEncoder passwords;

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
        mvc.perform(get("/api/student/me").header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isForbidden());
    }
}
