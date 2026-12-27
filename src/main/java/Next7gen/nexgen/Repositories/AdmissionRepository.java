package Next7gen.nexgen.Repositories;


import Next7gen.nexgen.Models.Admission;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AdmissionRepository extends MongoRepository<Admission, String> {
}