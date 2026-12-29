package Next7gen.nexgen.Repositories;


import Next7gen.nexgen.Models.Course;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CourseRepository extends MongoRepository<Course, String> {
    java.util.List<Course> findAllByName(String name);
}
