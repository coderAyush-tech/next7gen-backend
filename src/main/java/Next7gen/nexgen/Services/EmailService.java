package Next7gen.nexgen.Services;

import Next7gen.nexgen.Models.Admission;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private final JavaMailSender mailSender;
    private final String adminEmail;
    private final String fromEmail;
    @Value("${MAIL_SCRIPT_URL:}")
    private String scriptUrl = "";
    @Value("${MAIL_SCRIPT_SECRET:}")
    private String scriptSecret = "";

    public EmailService(JavaMailSender mailSender,
                        @Value("${admin.email}") String adminEmail,
                        @Value("${spring.mail.username}") String fromEmail) {
        this.mailSender = mailSender;
        this.adminEmail = adminEmail;
        this.fromEmail = fromEmail;
    }

    public NotificationResult sendAdmissionNotifications(Admission admission) {
        if (!scriptUrl.isBlank()) {
            return GoogleMail.send(scriptUrl.trim(), scriptSecret.trim(), admission.getEmail(), adminEmail,
                    buildStudentEmail(admission), buildAdminEmail(admission));
        }
        if (fromEmail.isBlank()) {
            log.warn("No admission mail transport configured");
            return new NotificationResult(false, false);
        }
        boolean studentDelivered = send("Application Received - Next7Gen Institute", admission.getEmail(), buildStudentEmail(admission));
        boolean adminDelivered = send("New Admission Application: " + admission.getName(), adminEmail, buildAdminEmail(admission));
        return new NotificationResult(studentDelivered, adminDelivered);
    }

    public boolean sendPortalCredentials(String recipient, String type, String id, String password) {
        String role = switch (type) {
            case "STUDENT" -> "Student";
            case "TEACHER" -> "Teacher";
            default -> throw new IllegalArgumentException("Unknown portal");
        };
        String portal = role.toLowerCase(java.util.Locale.ROOT);
        String message = """
                Welcome to Next7Gen Institute!

                Your %s account is ready. Sign in at
                https://nexts7ge.netlify.app/#/%s-login

                %s ID: %s
                Temporary password: %s

                After signing in, select Change password to set a private password.
                Keep these details private. If you did not expect this email, contact the institute.
                """.formatted(portal, portal, role, id, password);
        if (!scriptUrl.isBlank()) {
            return GoogleMail.send(scriptUrl.trim(), scriptSecret.trim(), recipient, "", message, "", role)
                    .studentDelivered();
        }
        return !fromEmail.isBlank() && send("Next7Gen " + role + " login details", recipient, message);
    }

    @org.springframework.scheduling.annotation.Async
    public void sendResetCode(String recipient, String code) {
        String message = "Your Next7Gen password reset code is " + code
                + ". It expires in 10 minutes. Never share it. If you did not request a reset, ignore this email.";
        if (!scriptUrl.isBlank()) {
            if (!GoogleMail.send(scriptUrl.trim(), scriptSecret.trim(), recipient, "", message, "").studentDelivered())
                log.warn("Password reset email could not be sent");
            return;
        }
        if (!fromEmail.isBlank()) send("Next7Gen password reset code", recipient, message);
    }

    private boolean send(String subject, String recipient, String body) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(recipient);
            message.setSubject(subject);
            message.setText(body);
            mailSender.send(message);
            log.info("Admission notification accepted by SMTP");
            return true;
        } catch (Exception exception) {
            log.error("SMTP notification failed: {}", exception.getClass().getSimpleName());
            return false;
        }
    }

    private String paymentDetails(Admission admission) {
        return admission.getFeePlan() == null ? valueOrNotProvided(admission.getPayment())
                : admission.getPayment() + " | " + admission.getFeePlan().summary();
    }

    private String buildStudentEmail(Admission admission) {
        return String.format("""
                Dear %s,

                Thank you for applying to Next7Gen Institute. We have received your application.

                Your application details:
                Name: %s
                Email: %s
                Phone: %s
                Course: %s
                Payment: %s
                Submitted: %s

                %s
                Our team will review your application and contact you within 24 hours.

                Best regards,
                Next7Gen Institute Team
                """, admission.getName(), admission.getName(), admission.getEmail(), admission.getPhone(),
                admission.getCourse(), paymentDetails(admission), admission.getTimestamp(),
                admission.getPaymentKey() == null ? "" : "Your private fee page (do not forward):\nhttps://nexts7ge.netlify.app/#/fees/" + admission.getPaymentKey() + "\n");
    }

    private String buildAdminEmail(Admission admission) {
        return String.format("""
                A new admission application has been received.

                Name: %s
                Email: %s
                Phone: %s
                Course: %s
                Payment: %s
                Message: %s
                Submitted: %s
                """, admission.getName(), admission.getEmail(), admission.getPhone(), admission.getCourse(),
                paymentDetails(admission), valueOrNotProvided(admission.getMessage()), admission.getTimestamp());
    }

    private String valueOrNotProvided(String value) {
        return value == null || value.isBlank() ? "Not provided" : value;
    }

    public record NotificationResult(boolean studentDelivered, boolean adminDelivered) {
        public boolean allDelivered() {
            return studentDelivered && adminDelivered;
        }
    }
}
