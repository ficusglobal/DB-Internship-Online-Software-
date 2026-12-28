package internship_registration.repository;

import internship_registration.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, String> {

    Optional<User> findByEmailOrMobileNo(String email, String mobileNo);

    // Login: email in any letter case, or the exact mobile number
    Optional<User> findFirstByEmailIgnoreCaseOrMobileNo(String email, String mobileNo);

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmail(String email);

    boolean existsByEmailIgnoreCase(String email);

    // Super admin changes a student's email: is it used by another account?
    boolean existsByEmailIgnoreCaseAndIdNot(String email, String id);

    boolean existsByMobileNo(String mobileNo);

    // Admin changes a mobile number: is it used by any OTHER account?
    boolean existsByMobileNoAndIdNot(String mobileNo, String id);
}