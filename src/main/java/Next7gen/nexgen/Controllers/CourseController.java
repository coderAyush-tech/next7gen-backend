package Next7gen.nexgen.Controllers;


import Next7gen.nexgen.Models.CourseView;
import org.springframework.http.CacheControl;
import Next7gen.nexgen.Repositories.CourseRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import java.util.List;

@RestController
@RequestMapping(value = "/api/courses", produces = MediaType.APPLICATION_JSON_VALUE)
public class CourseController {

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private Next7gen.nexgen.Services.CourseCatalog catalog;

    @GetMapping
    public ResponseEntity<List<CourseView>> getAllCourses() {
        var courses = catalog.all();
        long now = System.currentTimeMillis();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(courses.stream().map(c -> CourseView.of(c,now)).toList());
    }

    @GetMapping("/{id}")
    public ResponseEntity<CourseView> getCourseById(@PathVariable String id) {
        return courseRepository.findById(id)
                .map(c -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CourseView.of(c,System.currentTimeMillis())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
