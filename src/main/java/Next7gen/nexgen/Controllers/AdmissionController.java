package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.Admission;
import Next7gen.nexgen.Repositories.AdmissionRepository;
import Next7gen.nexgen.Services.EmailService;
import io.jsonwebtoken.Jwts;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping(value = "/api/admissions", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdmissionController {

    @Autowired
    private AdmissionRepository admissionRepository;

    @Autowired
    private EmailService emailService;

    @Value("${jwt.secret}")
    private String jwtSecret;

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> submitAdmission(@Valid @RequestBody Admission admission) {
        try {
            if (admission.getTimestamp() == null) {
                admission.setTimestamp(Instant.now().toString());
            }

            Admission saved = admissionRepository.save(admission);
            EmailService.NotificationResult notification = emailService.sendAdmissionNotifications(saved);

            if (!notification.allDelivered()) {
                return ResponseEntity.accepted().body(Map.of(
                        "success", true,
                        "message", "Application saved. If confirmation email does not arrive, please contact the institute.",
                        "id", saved.getId(),
                        "studentEmailSent", notification.studentDelivered(),
                        "adminEmailSent", notification.adminDelivered()
                ));
            }

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Application submitted successfully. A confirmation email has been sent.",
                    "id", saved.getId(),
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
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return false;
        }
        try {
            Jwts.parser().setSigningKey(jwtSecret).parseClaimsJws(authorization.substring(7));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
