package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.Admission;
import Next7gen.nexgen.Repositories.AdmissionRepository;
import Next7gen.nexgen.Services.EmailService;
import Next7gen.nexgen.Services.TokenService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import Next7gen.nexgen.Models.FeePlan;
import Next7gen.nexgen.Repositories.CourseRepository;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping(value = "/api/admissions", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdmissionController {

    @Autowired
    private AdmissionRepository admissionRepository;

    @Autowired
    private CourseRepository courses;

    @Autowired
    private EmailService emailService;

    @Autowired
    private TokenService tokenService;

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> submitAdmission(@Valid @RequestBody Admission admission) {
        try {
            String option = admission.getPayment();
            if (!java.util.Set.of(FeePlan.FULL, FeePlan.MONTHLY).contains(option)) {
                return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Choose a valid payment plan."));
            }
            var matches = courses.findAllByName(admission.getCourse());
            if (matches.size() != 1) {
                return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Please confirm the course with the institute."));
            }
            admission.setId(null);
            var now = Instant.now();
            admission.setTimestamp(now.toString());
            var view = Next7gen.nexgen.Models.CourseView.of(matches.getFirst(), now.toEpochMilli());
            var plan = FeePlan.FULL.equals(option) ? view.oneTimePlan() : view.monthlyPlan();
            if (plan != null && admission.getQuotedFeePaise() != null && admission.getQuotedFeePaise() != plan.feePaise()) {
                return ResponseEntity.status(409).body(Map.of("success",false,
                        "message","This course price changed. Review the updated fees before submitting again."));
            }
            admission.setFeePlan(plan);
            if (admission.getFeePlan() == null) {
                return ResponseEntity.badRequest().body(Map.of("success", false, "message", "Course fee unavailable. Please contact the institute."));
            }

            admission.setPaymentKey(java.util.UUID.randomUUID().toString());
            Admission saved = admissionRepository.save(admission);
            EmailService.NotificationResult notification = emailService.sendAdmissionNotifications(saved);

            if (!notification.allDelivered()) {
                return ResponseEntity.accepted().body(Map.of(
                        "success", true,
                        "message", notification.studentDelivered()
                                ? "Application saved. Confirmation email sent. The institute notification failed."
                                : "Application saved, but confirmation email could not be sent. Please contact the institute.",
                        "id", saved.getId(), "paymentKey", admission.getPaymentKey(),
                        "studentEmailSent", notification.studentDelivered(),
                        "adminEmailSent", notification.adminDelivered()
                ));
            }

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Application submitted successfully. A confirmation email has been sent.",
                    "id", saved.getId(), "paymentKey", admission.getPaymentKey(),
                    "studentEmailSent", true,
                    "adminEmailSent", true
            ));
        } catch (Exception exception) {
            return ResponseEntity.internalServerError()
                    .body(Map.of("success", false, "message", "Unable to submit application"));
        }
    }

    @GetMapping
    public ResponseEntity<?> getAllAdmissions(@RequestHeader(value = "Authorization", required = false) String authorization) {
        if (!hasValidToken(authorization)) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "Authentication is required"));
        }
        return ResponseEntity.ok(admissionRepository.findAll());
    }

    private boolean hasValidToken(String authorization) {
        return tokenService.subjectFor(authorization, "ADMIN") != null;
    }
}
