package Next7gen.nexgen.Controllers;



import Next7gen.nexgen.Models.Admin;
import Next7gen.nexgen.Models.Course;
import Next7gen.nexgen.Models.CourseOffer;
import Next7gen.nexgen.Models.FeePlan;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;
import Next7gen.nexgen.Repositories.AdminRepository;
import Next7gen.nexgen.Repositories.CourseRepository;
import Next7gen.nexgen.Services.TokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    @Autowired
    private TokenService tokenService;

    @Autowired
    private AdminRepository adminRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private Next7gen.nexgen.Services.CourseCatalog catalog;

    @Value("${admin.master.username}")
    private String masterUsername;

    @Value("${admin.master.password}")
    private String masterPassword;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @RequestMapping(method = RequestMethod.OPTIONS)
    public ResponseEntity<?> handleOptions() {
        return ResponseEntity.ok().build();
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> credentials) {
        try {
            String username = credentials.get("username");
            String password = credentials.get("password");

            System.out.println("🔐 Login attempt: " + username);

            if (masterUsername.equals(username) && !masterPassword.isBlank() && masterPassword.equals(password)) {
                String token = generateToken(username);
                Map<String, Object> response = new HashMap<>();
                response.put("token", token);
                response.put("username", username);
                response.put("role", "MASTER_ADMIN");
                response.put("success", true);
                System.out.println("✅ Master admin login successful: " + username);
                return ResponseEntity.ok(response);
            }

            Admin admin = adminRepository.findByUsername(username);
            if (admin != null && passwordEncoder.matches(password, admin.getPassword())) {
                String token = generateToken(username);
                Map<String, Object> response = new HashMap<>();
                response.put("token", token);
                response.put("username", username);
                response.put("role", admin.getRole());
                response.put("success", true);
                System.out.println("✅ Admin login successful: " + username);
                return ResponseEntity.ok(response);
            }

            System.out.println("❌ Login failed for: " + username);
            return ResponseEntity.status(401).body(Map.of(
                    "message", "Invalid credentials",
                    "success", false
            ));
        } catch (Exception e) {
            System.err.println("❌ Login error: " + e.getMessage());
            return ResponseEntity.status(500).body(Map.of(
                    "message", "Server error: " + e.getMessage(),
                    "success", false
            ));
        }
    }

    @PostMapping("/courses")
    public ResponseEntity<?> addCourse(@RequestBody Course course,
                                       @RequestHeader(value = "Authorization", required = false) String authHeader) {
        System.out.println("========================================");
        System.out.println("📝 Add Course Request Received");
        System.out.println("📝 Course Name: " + course.getName());
        System.out.println("========================================");

        String username = validateAndGetUsername(authHeader);
        if (username == null) {
            System.out.println("❌ Token validation failed!");
            return ResponseEntity.status(403).body(Map.of(
                    "message", "Forbidden - Invalid or expired token",
                    "success", false,
                    "error", "Token validation failed"
            ));
        }

        System.out.println("✅ Token validated successfully for user: " + username);

        try {
            course.setId(null);
            course.setOffer(null);
            course.setPricingRevision(null);
            Course saved = courseRepository.save(course);
            catalog.invalidate();
            System.out.println("✅ Course saved successfully: " + saved.getName());
            return ResponseEntity.ok(Map.of(
                    "message", "Course added successfully",
                    "course", saved,
                    "success", true
            ));
        } catch (Exception e) {
            System.err.println("❌ Error saving course: " + e.getMessage());
            return ResponseEntity.status(500).body(Map.of(
                    "message", "Failed to add course: " + e.getMessage(),
                    "success", false
            ));
        }
    }

    @Autowired
    private MongoTemplate mongo;

    private ResponseEntity<?> stalePricing() {
        return ResponseEntity.status(409).body(Map.of("message","Course pricing changed. Refresh before editing the offer."));
    }

    private org.springframework.data.mongodb.core.query.Query pricingMatch(String id, String revision) {
        return query(where("_id").is(id).and("pricingRevision").is(revision));
    }

    @PutMapping("/courses/{id}/offer")
    public ResponseEntity<?> saveOffer(@PathVariable String id, @RequestBody CourseOffer requested,
                                       @RequestParam(required=false) String revision,
                                       @RequestHeader(value="Authorization",required=false) String header) {
        if (validateAndGetUsername(header) == null) return ResponseEntity.status(403).build();
        var course = courseRepository.findById(id).orElse(null);
        if (course == null) return ResponseEntity.notFound().build();
        if (!java.util.Objects.equals(revision,course.getPricingRevision())) return stalePricing();
        long now = System.currentTimeMillis();
        var offer = requested.startsAt() == 0
                ? new CourseOffer(requested.type(),requested.units(),now,requested.endsAt()) : requested;
        if (offer.endsAt() <= now) return ResponseEntity.badRequest().body(Map.of("message","Choose a future end time."));
        var fee = FeePlan.calculate(course.getPrice(), FeePlan.MONTHLY);
        if (fee == null) return ResponseEntity.badRequest().body(Map.of("message","Set a numeric INR price first."));
        try {
            offer.reducedFee(fee.feePaise());
        } catch (IllegalArgumentException invalid) {
            return ResponseEntity.badRequest().body(Map.of("message",invalid.getMessage()));
        }
        var change = new Update().set("offer",offer).set("pricingRevision",java.util.UUID.randomUUID().toString());
        if (mongo.updateFirst(pricingMatch(id,revision),change,Course.class).getMatchedCount()!=1)
            return stalePricing();
        catalog.invalidate();
        return ResponseEntity.ok(Map.of("message","Offer saved."));
    }

    @DeleteMapping("/courses/{id}/offer")
    public ResponseEntity<?> removeOffer(@PathVariable String id,
                                         @RequestParam(required=false) String revision,
                                         @RequestHeader(value="Authorization",required=false) String header) {
        if (validateAndGetUsername(header) == null) return ResponseEntity.status(403).build();
        var change = new Update().unset("offer").set("pricingRevision",java.util.UUID.randomUUID().toString());
        if (mongo.updateFirst(pricingMatch(id,revision),change,Course.class).getMatchedCount()!=1)
            return stalePricing();
        catalog.invalidate();
        return ResponseEntity.ok(Map.of("message","Offer removed."));
    }

    @DeleteMapping("/courses/{id}")
    public ResponseEntity<?> deleteCourse(@PathVariable String id,
                                          @RequestHeader(value = "Authorization", required = false) String authHeader) {
        String username = validateAndGetUsername(authHeader);
        if (username == null) {
            return ResponseEntity.status(403).body(Map.of("message", "Forbidden", "success", false));
        }
        if (!courseRepository.existsById(id)) {
            return ResponseEntity.status(404).body(Map.of("message", "Course not found", "success", false));
        }
        courseRepository.deleteById(id);
        catalog.invalidate();
        return ResponseEntity.ok(Map.of("message", "Course deleted successfully", "success", true));
    }

    @PutMapping("/courses/{id}")
    public ResponseEntity<?> updateCourse(@PathVariable String id,
                                          @RequestBody Course course,
                                          @RequestHeader(value = "Authorization", required = false) String authHeader) {
        String username = validateAndGetUsername(authHeader);
        if (username == null) {
            return ResponseEntity.status(403).body(Map.of("message", "Forbidden", "success", false));
        }
        var existing = courseRepository.findById(id).orElse(null);
        if (existing==null) return ResponseEntity.notFound().build();
        boolean priceChanged = !java.util.Objects.equals(existing.getPrice(),course.getPrice());
        if (priceChanged && existing.getOffer()!=null && existing.getOffer().endsAt()>System.currentTimeMillis())
            return ResponseEntity.status(409).body(Map.of("message","Remove the offer before changing the price."));
        var change = new Update().set("name",course.getName()).set("price",course.getPrice())
                .set("duration",course.getDuration()).set("features",course.getFeatures())
                .set("description",course.getDescription());
        if (priceChanged) change.unset("offer").set("pricingRevision",java.util.UUID.randomUUID().toString());
        try {
            Course updated = mongo.findAndModify(pricingMatch(id,existing.getPricingRevision()),change,
                    org.springframework.data.mongodb.core.FindAndModifyOptions.options().returnNew(true), Course.class);
            if (updated==null) return stalePricing();
            catalog.invalidate();
            return ResponseEntity.ok(Map.of(
                    "message", "Course updated successfully",
                    "course", updated,
                    "success", true
            ));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of(
                    "message", "Failed to update course: " + e.getMessage(),
                    "success", false
            ));
        }
    }

    @PostMapping("/create")
    public ResponseEntity<?> createAdmin(@RequestBody Map<String, String> adminData,
                                         @RequestHeader(value = "Authorization", required = false) String authHeader) {
        String username = validateAndGetUsername(authHeader);
        if (username == null || !masterUsername.equals(username)) {
            return ResponseEntity.status(403).body(Map.of(
                    "message", "Only master admin can create new admins",
                    "success", false
            ));
        }

        String newUsername = adminData.get("username");
        String newPassword = adminData.get("password");
        String role = adminData.getOrDefault("role", "ADMIN");

        if (newUsername == null || newPassword == null || newUsername.trim().isEmpty() || newPassword.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Username and password are required",
                    "success", false
            ));
        }

        if (adminRepository.findByUsername(newUsername) != null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Username already exists",
                    "success", false
            ));
        }

        if ("MASTER_ADMIN".equals(role) || masterUsername.equals(newUsername)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Cannot create another master admin",
                    "success", false
            ));
        }

        Admin admin = new Admin();
        admin.setUsername(newUsername);
        admin.setPassword(passwordEncoder.encode(newPassword));
        admin.setRole(role);
        adminRepository.save(admin);

        return ResponseEntity.ok(Map.of(
                "message", "Admin created successfully",
                "username", newUsername,
                "role", role,
                "success", true
        ));
    }

    @GetMapping("/all")
    public ResponseEntity<?> getAllAdmins(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        String username = validateAndGetUsername(authHeader);
        if (username == null || !masterUsername.equals(username)) {
            return ResponseEntity.status(403).body(Map.of(
                    "message", "Only master admin can view all admins",
                    "success", false
            ));
        }

        List<Admin> admins = adminRepository.findAll();
        admins.forEach(admin -> admin.setPassword(null));
        return ResponseEntity.ok(Map.of(
                "admins", admins,
                "success", true
        ));
    }

    @DeleteMapping("/delete/{username}")
    public ResponseEntity<?> deleteAdmin(@PathVariable String username,
                                         @RequestHeader(value = "Authorization", required = false) String authHeader) {
        String currentUser = validateAndGetUsername(authHeader);
        if (currentUser == null || !masterUsername.equals(currentUser)) {
            return ResponseEntity.status(403).body(Map.of(
                    "message", "Only master admin can delete admins",
                    "success", false
            ));
        }

        if (masterUsername.equals(username)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Cannot delete master admin",
                    "success", false
            ));
        }

        Admin admin = adminRepository.findByUsername(username);
        if (admin == null) {
            return ResponseEntity.status(404).body(Map.of(
                    "message", "Admin not found",
                    "success", false
            ));
        }

        adminRepository.delete(admin);
        return ResponseEntity.ok(Map.of(
                "message", "Admin deleted successfully",
                "success", true
        ));
    }

    private String generateToken(String username) {
        return tokenService.issue(username, "ADMIN");
    }

    private String validateAndGetUsername(String authHeader) {
        return tokenService.subjectFor(authHeader, "ADMIN");
    }
}
