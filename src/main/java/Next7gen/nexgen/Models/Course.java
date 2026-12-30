package Next7gen.nexgen.Models;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "courses")
public class Course {
    @Id
    private String id;
    private String name;
    private String price;
    private String duration;
    private String features;
    private String description;

    private String pricingRevision;
    public String getPricingRevision() { return pricingRevision; }
    public void setPricingRevision(String revision) { this.pricingRevision = revision; }

    private CourseOffer offer;
    public CourseOffer getOffer() { return offer; }
    public void setOffer(CourseOffer offer) { this.offer = offer; }

    // Constructors
    public Course() {}

    public Course(String name, String price, String duration, String features, String description) {
        this.name = name;
        this.price = price;
        this.duration = duration;
        this.features = features;
        this.description = description;
    }

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPrice() { return price; }
    public void setPrice(String price) { this.price = price; }

    public String getDuration() { return duration; }
    public void setDuration(String duration) { this.duration = duration; }

    public String getFeatures() { return features; }
    public void setFeatures(String features) { this.features = features; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}