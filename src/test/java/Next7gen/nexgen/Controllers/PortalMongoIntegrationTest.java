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
@SpringBootTest(properties = {"jwt.secret=dGVzdC1qd3Qtc2VjcmV0LXN1ZmZpY2llbnRseS1sb25n", "admin.master.username=admin", "spring.mongodb.database=portal_test","CLASSROOM_INDEXES=true"})
@AutoConfigureMockMvc
class PortalMongoIntegrationTest {
    @DynamicPropertySource
    static void mongo(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> System.getenv("PORTAL_MONGO_TEST_URI"));
    }

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    Next7gen.nexgen.Services.EmailService mail;
    @Autowired MockMvc mvc;
    @Test
    void upiFees() throws Exception {
        var a = new Next7gen.nexgen.Models.Admission();
        a.setName("Test");
        a.setCourse("Demo");
        a.setPayment("Installments (2 Months)");
        a.setEmail("test@example.com");
        a.setPaymentKey(java.util.UUID.randomUUID().toString());
        a.setFeePlan(new Next7gen.nexgen.Models.FeePlan(10001,0,java.util.List.of(5001L,5000L)));
        db.insert(a);
        try {
            String fees = "/api/payments/fees", review = "/api/payments/review", auth = "Authorization";
            String student = "Bearer "+a.getPaymentKey(), master = "Bearer "+tokens.issue("admin","ADMIN");
            mvc.perform(get(fees)).andExpect(status().isForbidden());
            mvc.perform(get(review).param("status","Pending").header(auth,student)).andExpect(status().isForbidden());
            String body = mvc.perform(get(fees).header(auth,student)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            String png = JsonPath.read(body,"$.qr");
            var im = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(png)));
            var src = new com.google.zxing.RGBLuminanceSource(320,320,im.getRGB(0,0,320,320,null,0,320));
            var qr = new com.google.zxing.qrcode.QRCodeReader().decode(new com.google.zxing.BinaryBitmap(
                    new com.google.zxing.common.HybridBinarizer(src))).getText();
            assertEquals("upi://pay?pa=9006569730%40kotakbank&pn=AYUSH%20VERMA&am=50.01&cu=INR",qr);
            String claim = """
                    {"step":0,"utr":"012345678901","amount":1,"vpa":"9006569730@kotakbank"}
                    """;
            var json = MediaType.APPLICATION_JSON;
            mvc.perform(post(fees).header(auth,student).contentType(json).content(claim.replace("0123","a")))
                    .andExpect(status().isBadRequest());
            for (boolean approve : new boolean[]{false,true}) {
                mvc.perform(post(fees).header(auth,student).contentType(json).content(claim)).andExpect(status().isOk());
                mvc.perform(post(fees).header(auth,student).contentType(json).content(claim)).andExpect(status().isConflict());
                mvc.perform(get(fees).header(auth,student)).andExpect(jsonPath("$.qr").doesNotExist());
                String queue = mvc.perform(get(review).header(auth,master).param("status","Pending"))
                        .andExpect(jsonPath("$[0].amount").value(5001)).andReturn().getResponse().getContentAsString();
                String path = review+"/"+JsonPath.read(queue,"$[0]._id");
                String decision = "{\"approve\":"+approve+",\"utr\":\"012345678901\",\"reason\":\"Check UTR\"}";
                mvc.perform(put(path).header(auth,student).contentType(json).content(decision)).andExpect(status().isForbidden());
                mvc.perform(put(path).header(auth,master).contentType(json).content(decision)).andExpect(status().isOk());
                mvc.perform(put(path).header(auth,master).contentType(json).content(decision)).andExpect(status().isConflict());
            }
            mvc.perform(get(fees).header(auth,student)).andExpect(jsonPath("$.step").value(1))
                    .andExpect(jsonPath("$.rows[0].receipt").isNotEmpty());
            mvc.perform(post(fees).header(auth,student).contentType(json).content(claim.replace(":0",":1")))
                    .andExpect(status().isConflict());
        } finally {
            db.remove(a);
            db.remove(org.springframework.data.mongodb.core.query.Query.query(
                    org.springframework.data.mongodb.core.query.Criteria.where("admissionId").is(a.getId())),"upi_claims");
        }
    }

    @Test
    void timedOfferControlsAdmissionAndCatalog() throws Exception {
        var course = db.insert(new Next7gen.nexgen.Models.Course("Offer demo","₹10,000","2 months","",""));
        var id = course.getId();
        String admin = "Bearer " + tokens.issue("admin","ADMIN");
        String path = "/api/admin/courses/"+id+"/offer";
        String data = """
                {"type":"PERCENT","units":2000,"startsAt":0,"endsAt":4102444800000}
                """;
        mvc.perform(get("/api/courses")).andExpect(status().isOk());
        mvc.perform(put(path).header("Authorization","Bearer "+tokens.issue("student","STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content(data)).andExpect(status().isForbidden());
        for (String invalid : java.util.List.of(data.replace("2000","10001"),data.replace("4102444800000","1"),
                data.replace("PERCENT","AMOUNT").replace("2000","1000001"))) {
            mvc.perform(put(path).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON)
                    .content(invalid)).andExpect(status().isBadRequest());
        }
        mvc.perform(put(path).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON)
                .content(data)).andExpect(status().isOk());
        mvc.perform(get("/api/courses")).andExpect(jsonPath("$[0].oneTimePlan.paymentsPaise[0]").value(760000));
        mvc.perform(get("/api/courses/"+id)).andExpect(jsonPath("$.monthlyPlan.paymentsPaise[0]").value(400000))
                .andExpect(jsonPath("$.price").value("₹10,000"));
        String admission = """
                {"name":"Demo","phone":"9876543210","email":"demo@example.com","course":"Offer demo",
                 "payment":"One Time Payment","quotedFeePaise":800000}
                """;
        org.mockito.Mockito.when(mail.sendAdmissionNotifications(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new Next7gen.nexgen.Services.EmailService.NotificationResult(true,true));
        mvc.perform(post("/api/admissions").contentType(MediaType.APPLICATION_JSON).content(admission))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paymentKey").isNotEmpty());
        mvc.perform(get("/api/admissions").header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].paymentKey").doesNotExist());
        var saved = db.findAll(Next7gen.nexgen.Models.Admission.class).getFirst();
        assertEquals(java.util.List.of(760000L),saved.getFeePlan().paymentsPaise());
        mvc.perform(get("/api/payments/fees").header("Authorization","Bearer "+saved.getPaymentKey()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].amount").value(760000));
        mvc.perform(delete(path)).andExpect(status().isForbidden());
        mvc.perform(delete(path).header("Authorization",admin)).andExpect(status().isConflict());
        mvc.perform(put(path).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON)
                .content(data)).andExpect(status().isConflict());
        String revision = db.findById(id,Next7gen.nexgen.Models.Course.class).getPricingRevision();
        mvc.perform(put("/api/admin/courses/"+id).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"price\":\"20000\"}")).andExpect(status().isConflict());
        String fixed = data.replace("PERCENT","AMOUNT").replace("2000","125050");
        mvc.perform(put(path).param("revision",revision).header("Authorization",admin)
                .contentType(MediaType.APPLICATION_JSON).content(fixed)).andExpect(status().isOk());
        mvc.perform(get("/api/courses/"+id))
                .andExpect(jsonPath("$.monthlyPlan.feePaise").value(874950))
                .andExpect(jsonPath("$.oneTimePlan.paymentsPaise[0]").value(831202));
        mvc.perform(delete(path).param("revision",revision).header("Authorization",admin)).andExpect(status().isConflict());
        String updatedRevision = db.findById(id,Next7gen.nexgen.Models.Course.class).getPricingRevision();
        assertNotEquals(revision,updatedRevision);
        mvc.perform(delete(path).param("revision",updatedRevision).header("Authorization",admin)).andExpect(status().isOk());
        mvc.perform(post("/api/admissions").contentType(MediaType.APPLICATION_JSON).content(admission))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/courses/"+id)).andExpect(jsonPath("$.monthlyPlan.feePaise").value(1000000));
        course.setOffer(new Next7gen.nexgen.Models.CourseOffer("AMOUNT",150000,100,200));
        for (long time : new long[]{99,100,199,200}) {
            var view = Next7gen.nexgen.Models.CourseView.of(course,time);
            assertEquals(time>=100 && time<200 ? 850000L : 1000000L,view.monthlyPlan().feePaise());
        }
    }

    @Autowired org.springframework.data.mongodb.core.MongoTemplate db;

    @Test
    void readinessAndIndexes() throws Exception {
        mvc.perform(get("/api/ready").header("Origin","https://nexts7ge.netlify.app"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ready").value(true))
                .andExpect(header().string("Cache-Control","no-store"));
        org.awaitility.Awaitility.await().until(() -> db.indexOps("classroom_items").getIndexInfo().size() >= 3);
        assertTrue(db.indexOps(PortalAccount.class).getIndexInfo().size() >= 3);
    }
    @Autowired TokenService tokens;
    @Autowired PortalAccountRepository accounts;
    @Autowired PasswordEncoder passwords;
    private String send(String token, String body, int statusCode) throws Exception {
        var response = mvc.perform(post("/api/classroom").header("Authorization",token)
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(statusCode)).andReturn().getResponse();
        return statusCode==201 ? JsonPath.read(response.getContentAsString(),"$.id") : "";
    }

    @Test
    void classroomSharingDecisionsAndRevocation() throws Exception {
        String path = "/api/classroom";
        String admin = "Bearer " + tokens.issue("admin","ADMIN");
        String group = "Group-" + java.util.UUID.randomUUID();
        String[] ids = new String[4], auth = new String[4];
        for (int i=0;i<4;i++) {
            String role = i==0 ? "teacher" : "student";
            String data = """
                    {"fullName":"Person","email":"demo@example.com","phone":"9876543210","batch":"%s"}
                    """.formatted(i==3 ? "Other" : group);
            String result = mvc.perform(post("/api/admin/"+role+"s").header("Authorization",admin)
                    .contentType(MediaType.APPLICATION_JSON).content(data)).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            ids[i] = JsonPath.read(result,"$.credentialId");
            auth[i] = "Bearer "+tokens.issue(ids[i],role.toUpperCase(java.util.Locale.ROOT));
        }
        String teacher = auth[0], student = auth[1];
        String assign = """
                {"fullName":"Teacher","email":"demo@example.com","phone":"9876543210","batches":"%s"}
                """.formatted(group);
        mvc.perform(get(path)).andExpect(status().isForbidden());
        mvc.perform(get(path+"/batches").header("Authorization",teacher)).andExpect(status().isForbidden());
        mvc.perform(get(path+"/batches").header("Authorization",admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$",org.hamcrest.Matchers.hasItem(group)));
        mvc.perform(get(path).header("Authorization",teacher)).andExpect(jsonPath("$.students.length()").value(0));
        String edit = "/api/admin/teachers/"+ids[0];
        mvc.perform(put(edit).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON).content(assign))
                .andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization",teacher)).andExpect(jsonPath("$.students.length()").value(2))
                .andExpect(jsonPath("$.students[0].email").doesNotExist());
        String file = """
                {"kind":"result","batch":"%s","student":"%s","title":"Test","pdf":"JVBERi0xLjQK"}
                """.formatted(group,ids[1]);
        send(student,file,403);
        send(teacher,file.replace(ids[1],ids[3]),403);
        send(teacher,file.replace(ids[1],""),400);
        send(teacher,file.replace("JVBERi0xLjQK","invalid"),400);
        String url = path+"/"+send(teacher,file,201)+"/file";
        mvc.perform(get(url).header("Authorization",student)).andExpect(status().isOk()).andExpect(jsonPath("$.pdf").exists());
        mvc.perform(get(url).header("Authorization",auth[2])).andExpect(status().isNotFound());
        mvc.perform(get(url).header("Authorization",auth[3])).andExpect(status().isNotFound());
        mvc.perform(get(path).header("Authorization",auth[2])).andExpect(jsonPath("$.items.length()").value(0));
        String notice = """
                {"kind":"announcement","title":"Exam","batch":"%s"}
                """.formatted(group);
        send(teacher,notice,201);
        send(student,notice,403);
        send(teacher,notice.replace("announcement","recording\",\"link\":\"https://example.com/video"),201);
        send(teacher,file.replace("result","material").replace(ids[1],""),201);
        mvc.perform(get(path).header("Authorization",auth[2])).andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0]._id").exists());
        mvc.perform(get(path).header("Authorization",auth[3])).andExpect(jsonPath("$.items.length()").value(0));
        String task = send(teacher,file.replace(ids[1],"").replace("result","assignment\",\"date\":\"2030-01-01"),201);
        String submission = file.replace("result","submission\",\"parent\":\""+task);
        String sub = send(student,submission,201);
        send(student,submission,409);
        mvc.perform(put(path+"/"+sub).header("Authorization",teacher).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"90/100\"}")).andExpect(status().isNoContent());
        String leave = send(student,"""
                {"kind":"leave","title":"Travel","date":"2030-01-01","end":"2030-01-02","batch":"%s"}
                """.formatted(group),201);
        int expected = 403;
        for (String who : new String[]{student,teacher,teacher}) {
            var response = mvc.perform(put(path+"/"+leave).header("Authorization",who).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"Approved\"}")).andReturn().getResponse();
            assertEquals(expected,response.getStatus());
            expected = expected==403 ? 204 : 409;
        }
        String mark = """
                {"kind":"attendance","student":"%s","title":"Absent","date":"2030-01-01","batch":"%s"}
                """.formatted(ids[1],group);
        assertEquals(send(teacher,mark,201),send(teacher,mark.replace("Absent","Present"),201));
        String meeting = """
                {"kind":"meeting","batch":"%s","title":"Java","date":"2099-01-01T12:00:00Z","end":"2099-01-01T13:00:00Z","link":"https://meet.google.com/test"}
                """.formatted(group);
        send(teacher,meeting.replace("https","http"),400);
        String event = path+"/"+send(teacher,meeting,201);
        mvc.perform(put(event).header("Authorization",teacher).contentType(MediaType.APPLICATION_JSON)
                .content(meeting.replace("Java","React"))).andExpect(status().isNoContent());
        String snapshot = mvc.perform(get(path).header("Authorization",student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].pdf").doesNotExist()).andReturn().getResponse().getContentAsString();
        for (String word : java.util.List.of("React","Approved","90/100","Present")) assertTrue(snapshot.contains(word));
        mvc.perform(delete(event).header("Authorization",student)).andExpect(status().isForbidden());
        mvc.perform(delete(event).header("Authorization",teacher)).andExpect(status().isNoContent());
        mvc.perform(put(edit).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON)
                .content(assign.replace(group,""))).andExpect(status().isOk());
        mvc.perform(get(url).header("Authorization",teacher)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/admin/students/"+ids[1]).header("Authorization",admin)).andExpect(status().isNoContent());
        mvc.perform(get(path).header("Authorization",student)).andExpect(status().isForbidden());
        mvc.perform(put(edit).header("Authorization",admin).contentType(MediaType.APPLICATION_JSON)
                .content(assign)).andExpect(status().isOk());
        mvc.perform(get(url).header("Authorization",teacher)).andExpect(status().isNotFound());
        for (String id: ids) accounts.deleteById(id);
    }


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
