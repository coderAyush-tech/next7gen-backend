package Next7gen.nexgen.Services;

import Next7gen.nexgen.Services.EmailService.NotificationResult;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import tools.jackson.databind.json.JsonMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

final class GoogleMail {
    private static final Logger log = LoggerFactory.getLogger(GoogleMail.class);
    private static final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final JsonMapper json = new JsonMapper();
    private static final NotificationResult FAILED = new NotificationResult(false, false);

    static NotificationResult send(String url, String secret, String student, String admin,
                                   String confirmation, String notification) {
        return send(url, secret, student, admin, confirmation, notification, "");
    }

    static NotificationResult send(String url, String secret, String student, String admin,
                                   String confirmation, String notification, String portal) {
        try {
            if (!url.matches("https://script[.]google[.]com/macros/s/[a-zA-Z0-9_-]+/exec")
                    || secret.length() < 32) {
                log.error("Invalid admission mail script configuration");
                return FAILED;
            }
            var payload = Map.of("secret", secret, "student", student, "admin", admin,
                    "confirmation", confirmation, "notification", notification, "portal", portal);
            var request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) return parseResult(response.body());
            log.warn("Google mail script returned HTTP {}", response.statusCode());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Mail script request failed: {}", e.getClass().getSimpleName());
        }
        return FAILED;
    }

    static NotificationResult parseResult(String body) {
        var result = json.readTree(body);
        var status = new NotificationResult(Boolean.TRUE.equals(result.path("student").booleanValue(false)),
                Boolean.TRUE.equals(result.path("admin").booleanValue(false)));
        if (!status.allDelivered()) log.warn("Incomplete admission notifications: {}", status);
        return status;
    }
}
