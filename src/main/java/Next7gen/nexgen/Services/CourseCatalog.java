package Next7gen.nexgen.Services;

import Next7gen.nexgen.Models.Course;
import Next7gen.nexgen.Repositories.CourseRepository;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class CourseCatalog {
    private final CourseRepository courses;
    private List<Course> snapshot;
    private long expires;

    public CourseCatalog(CourseRepository courses) {
        this.courses = courses;
    }

    public synchronized List<Course> all() {
        if (snapshot == null || System.nanoTime() - expires >= 0) {
            snapshot = List.copyOf(courses.findAll());
            expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        }
        return snapshot;
    }

    public synchronized void invalidate() {
        snapshot = null;
    }
}
