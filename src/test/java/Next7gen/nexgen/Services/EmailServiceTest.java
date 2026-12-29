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
