package internship_registration.repository;

import internship_registration.entity.College;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface CollegeRepository extends JpaRepository<College, Integer> {

    // SELECT ... FOR UPDATE: acceptance letters of one college get their serial numbers one at a time
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from College c where c.id = :id")
    Optional<College> findByIdForUpdate(@Param("id") Integer id);

    // Required for the cascading dropdown in the UI
    List<College> findByUniversityIdAndDistrictIdAndIsActiveTrue(Integer universityId, Integer districtId);

    // College search box (filtered in memory: the list is small)
    List<College> findByIsActiveTrue();

    // Duplicate checks (case-insensitive)
    boolean existsByUniversityIdAndDistrictIdAndNameIgnoreCase(Integer universityId, Integer districtId, String name);

    boolean existsByCodeIgnoreCase(String code);

    // Same checks for updates: ignore the record being edited
    boolean existsByUniversityIdAndDistrictIdAndNameIgnoreCaseAndIdNot(
            Integer universityId, Integer districtId, String name, Integer id);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, Integer id);

    // Admin lists (active and inactive)
    List<College> findByUniversityId(Integer universityId);

    List<College> findByDistrictId(Integer districtId);

    List<College> findByUniversityIdAndDistrictId(Integer universityId, Integer districtId);

    // Used to block deleting a university or district that still has colleges
    long countByUniversityId(Integer universityId);

    long countByDistrictId(Integer districtId);
}