package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.Admission;
import Next7gen.nexgen.Models.Course;
import Next7gen.nexgen.Repositories.AdmissionRepository;
import Next7gen.nexgen.Repositories.CourseRepository;
import Next7gen.nexgen.Services.EmailService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PublicApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CourseRepository courseRepository;

    @Autowired
    private Next7gen.nexgen.Services.CourseCatalog catalog;

    @org.junit.jupiter.api.BeforeEach
    void resetCache() { catalog.invalidate(); }

    @Test
    void catalogSharesReadsUntilInvalidated() throws Exception {
        when(courseRepository.findAll()).thenReturn(List.of());
        mockMvc.perform(get("/api/courses")).andExpect(status().isOk());
        mockMvc.perform(get("/api/courses")).andExpect(status().isOk());
        org.mockito.Mockito.verify(courseRepository).findAll();
        catalog.invalidate();
        mockMvc.perform(get("/api/courses")).andExpect(status().isOk());
        org.mockito.Mockito.verify(courseRepository, org.mockito.Mockito.times(2)).findAll();
    }

    @MockitoBean
    private AdmissionRepository admissionRepository;

    @MockitoBean
    private EmailService emailService;

    @Test
    void coursesReturnsJsonCourseRecordsForTheFrontend() throws Exception {
        Course course = new Course("Java Full Stack", "29999", "6 months", "Live classes", "Job-focused Java course");
        course.setId("course-1");
        when(courseRepository.findAll()).thenReturn(List.of(course));

        mockMvc.perform(get("/api/courses").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$[0].id").value("course-1"))
                .andExpect(jsonPath("$[0].name").value("Java Full Stack"))
                .andExpect(jsonPath("$[0].price").value("29999"))
                .andExpect(jsonPath("$[0].duration").value("6 months"))
                .andExpect(jsonPath("$[0].features").value("Live classes"))
                .andExpect(jsonPath("$[0].description").value("Job-focused Java course"));
    }

    @Test
    void admissionSavesAndReturnsJsonSuccessResponse() throws Exception {
        when(courseRepository.findAllByName("Java Full Stack")).thenReturn(List.of(
                new Course("Java Full Stack", "₹10,000", "", "", "")));
        when(admissionRepository.save(any(Admission.class))).thenAnswer(invocation -> {
            Admission saved = invocation.getArgument(0);
            org.junit.jupiter.api.Assertions.assertEquals(List.of(950000L), saved.getFeePlan().paymentsPaise());
            saved.setId("admission-1");
            return saved;
        });
        when(emailService.sendAdmissionNotifications(any(Admission.class)))
                .thenReturn(new EmailService.NotificationResult(true, true));

        mockMvc.perform(post("/api/admissions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Asha Kumar","email":"asha@example.com","phone":"9876543210","course":"Java Full Stack","payment":"One Time Payment"}
                                """))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.id").value("admission-1"))
                .andExpect(jsonPath("$.studentEmailSent").value(true))
                .andExpect(jsonPath("$.adminEmailSent").value(true));
    }

    @Test
    void rejectsScholarship() throws Exception {
        mockMvc.perform(post("/api/admissions").contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Asha","email":"asha@example.com","phone":"9876543210","course":"Java","payment":"Scholarship"}
                """)).andExpect(status().isBadRequest());
        org.mockito.Mockito.verifyNoInteractions(admissionRepository, emailService);
    }

    @Test
    void rejectsThreeMonths() throws Exception {
        mockMvc.perform(post("/api/admissions").contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Asha","email":"asha@example.com","phone":"9876543210","course":"Java","payment":"Installments (3 Months)"}
                """)).andExpect(status().isBadRequest());
        org.mockito.Mockito.verifyNoInteractions(admissionRepository, emailService);
    }

    @Test
    void savesMonthlyFeeBeforePartialMailFailure() throws Exception {
        when(courseRepository.findAllByName("Java")).thenReturn(List.of(new Course("Java", "10000", "", "", "")));
        when(admissionRepository.save(any(Admission.class))).thenAnswer(invocation -> {
            Admission saved = invocation.getArgument(0);
            org.junit.jupiter.api.Assertions.assertEquals(List.of(500000L, 500000L), saved.getFeePlan().paymentsPaise());
            saved.setId("test-2");
            return saved;
        });
        when(emailService.sendAdmissionNotifications(any())).thenReturn(new EmailService.NotificationResult(false, true));
        mockMvc.perform(post("/api/admissions").contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Asha","email":"asha@example.com","phone":"9876543210","course":"Java","payment":"Installments (2 Months)"}
                """)).andExpect(status().isAccepted()).andExpect(jsonPath("$.studentEmailSent").value(false))
                .andExpect(jsonPath("$.adminEmailSent").value(true)).andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void invalidAdmissionReturnsClearJsonValidationErrors() throws Exception {
        mockMvc.perform(post("/api/admissions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","email":"not-an-email","phone":"12","course":""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors.name").value("Name is required"))
                .andExpect(jsonPath("$.errors.email").value("Email must be valid"))
                .andExpect(jsonPath("$.errors.phone").value("Phone must be valid"))
                .andExpect(jsonPath("$.errors.course").value("Course is required"));
    }

    @Test
    void databaseOutageReturnsJsonInsteadOfAnHtmlErrorPage() throws Exception {
        when(courseRepository.findAll())
                .thenThrow(new DataAccessResourceFailureException("MongoDB unavailable"));

        mockMvc.perform(get("/api/courses").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("The database is temporarily unavailable. Please try again shortly."));
    }
}
