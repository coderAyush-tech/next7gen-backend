package Next7gen.nexgen.Models;



import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Document(collection = "admissions")
public class Admission {
    @Id
    private String id;
    @NotBlank(message = "Name is required")
    private String name;
    @NotBlank(message = "Email is required")
    @Email(message = "Email must be valid")
    private String email;
    @NotBlank(message = "Phone is required")
    @Pattern(regexp = "^[0-9+() -]{7,20}$", message = "Phone must be valid")
    private String phone;
    @NotBlank(message = "Course is required")
    private String course;
    @NotBlank(message = "Choose a payment option")
    private String payment;
    private FeePlan feePlan;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String paymentKey;
    public String getPaymentKey() { return paymentKey; }
    public void setPaymentKey(String paymentKey) { this.paymentKey = paymentKey; }
    @org.springframework.data.annotation.Transient
    private Long quotedFeePaise;
    public Long getQuotedFeePaise() { return quotedFeePaise; }
    public void setQuotedFeePaise(Long quotedFeePaise) { this.quotedFeePaise = quotedFeePaise; }

    public FeePlan getFeePlan() { return feePlan; }
    public void setFeePlan(FeePlan feePlan) { this.feePlan = feePlan; }
    private String message;
    private String timestamp;

    // Constructors
    public Admission() {}

    public Admission(String name, String email, String phone, String course,
                     String payment, String message, String timestamp) {
        this.name = name;
        this.email = email;
        this.phone = phone;
        this.course = course;
        this.payment = payment;
        this.message = message;
        this.timestamp = timestamp;
    }

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getCourse() { return course; }
    public void setCourse(String course) { this.course = course; }

    public String getPayment() { return payment; }
    public void setPayment(String payment) { this.payment = payment; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }
}
