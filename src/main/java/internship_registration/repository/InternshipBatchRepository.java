package internship_registration.repository;
import internship_registration.entity.InternshipBatch;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InternshipBatchRepository extends JpaRepository<InternshipBatch, Integer> {
    List<InternshipBatch> findByCourseIdAndIsActiveTrue(Integer courseId);

    // Admin list (active and inactive) and delete check
    List<InternshipBatch> findByCourseId(Integer courseId);

    long countByCourseId(Integer courseId);

    // Unique batch name within a course (case-insensitive). The database has the same rule:
    // UNIQUE KEY uk_batches_course_name (course_id, batch_name)
    boolean existsByCourseIdAndBatchNameIgnoreCase(Integer courseId, String batchName);

    boolean existsByCourseIdAndBatchNameIgnoreCaseAndIdNot(Integer courseId, String batchName, Integer id);

    // SELECT ... FOR UPDATE: locks the batch row until the transaction ends, so two students registering
    // at the same moment are handled one after the other and can't both take the last seat.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from InternshipBatch b where b.id = :id")
    Optional<InternshipBatch> findByIdForUpdate(@Param("id") Integer id);
}