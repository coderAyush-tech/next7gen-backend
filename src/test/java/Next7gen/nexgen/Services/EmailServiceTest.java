package Next7gen.nexgen.Services;

import Next7gen.nexgen.Models.Admission;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class EmailServiceTest {

    @Test
    void sendsIndividualPortalLinksAndPasswordsWithoutAdminCopies() {
        JavaMailSender sender = mock(JavaMailSender.class);
        var mail = new EmailService(sender, "admin@example.com", "sender@example.com");
        assertTrue(mail.sendPortalCredentials("learner@example.com", "STUDENT", "STU-example", "first-pass"));
        assertTrue(mail.sendPortalCredentials("faculty@example.com", "TEACHER", "TCH-example", "second-pass"));
        var messages = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender, times(2)).send(messages.capture());
        var student = messages.getAllValues().get(0);
        var teacher = messages.getAllValues().get(1);
        assertEquals(java.util.List.of("learner@example.com"), java.util.List.of(student.getTo()));
        assertEquals(java.util.List.of("faculty@example.com"), java.util.List.of(teacher.getTo()));
        assertTrue(student.getText().contains("/#/student-login") && student.getText().contains("Student ID: STU-example")
                && student.getText().contains("Temporary password: first-pass"));
        assertTrue(teacher.getText().contains("/#/teacher-login") && teacher.getText().contains("Teacher ID: TCH-example")
                && teacher.getText().contains("Temporary password: second-pass"));
    }

    @Test
    void preservesPartialDelivery() {
        assertEquals(new EmailService.NotificationResult(false, true),
                GoogleMail.parseResult("{\"student\":false,\"admin\":true}"));
    }

    @Test
    void sendsConfirmationToStudentAndNotificationToAdmin() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        EmailService emailService = new EmailService(mailSender, "ayushcoder69@gmail.com", "sender@gmail.com");
        Admission admission = new Admission("Riya", "riya@example.com", "9876543210", "Java", "Paid", "Please call", "2026-07-17T10:00:00Z");

        EmailService.NotificationResult result = emailService.sendAdmissionNotifications(admission);

        ArgumentCaptor<SimpleMailMessage> messages = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, times(2)).send(messages.capture());
        assertEquals("riya@example.com", messages.getAllValues().get(0).getTo()[0]);
        assertEquals("ayushcoder69@gmail.com", messages.getAllValues().get(1).getTo()[0]);
        assertTrue(result.allDelivered());
    }
}
