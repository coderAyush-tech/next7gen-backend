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

    public EmailService(JavaMailSender mailSender,
                        @Value("${admin.email}") String adminEmail,
                        @Value("${spring.mail.username}") String fromEmail) {
        this.mailSender = mailSender;
        this.adminEmail = adminEmail;
        this.fromEmail = fromEmail;
    }

    public NotificationResult sendAdmissionNotifications(Admission admission) {
        boolean studentDelivered = send("Application Received - Next7Gen Institute", admission.getEmail(), buildStudentEmail(admission));
        boolean adminDelivered = send("New Admission Application: " + admission.getName(), adminEmail, buildAdminEmail(admission));
        return new NotificationResult(studentDelivered, adminDelivered);
    }

    private boolean send(String subject, String recipient, String body) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(recipient);
            message.setSubject(subject);
            message.setText(body);
            mailSender.send(message);
            log.info("Admission notification sent to {}", recipient);
            return true;
        } catch (Exception exception) {
            log.error("Unable to send admission notification to {}", recipient, exception);
            return false;
        }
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

                Our team will review your application and contact you within 24 hours.

                Best regards,
                Next7Gen Institute Team
                """, admission.getName(), admission.getName(), admission.getEmail(), admission.getPhone(),
                admission.getCourse(), valueOrNotProvided(admission.getPayment()), admission.getTimestamp());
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
                valueOrNotProvided(admission.getPayment()), valueOrNotProvided(admission.getMessage()), admission.getTimestamp());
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
