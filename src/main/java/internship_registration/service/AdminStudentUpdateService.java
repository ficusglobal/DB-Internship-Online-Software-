package internship_registration.service;

import internship_registration.dto.AdminStudentUpdateRequest;
import internship_registration.entity.MajorSubject;
import internship_registration.entity.Student;
import internship_registration.entity.User;
import internship_registration.exception.DuplicateResourceException;
import internship_registration.repository.MajorSubjectRepository;
import internship_registration.repository.StudentRepository;
import internship_registration.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Super admin corrects a student's details: full name, father's name, mobile number, major subject.
 * Only the fields sent change. The acceptance letter and the QR check page read these details live,
 * so they show the corrected values right away (the letter number does not change).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminStudentUpdateService {

    private final StudentRepository studentRepository;
    private final UserRepository userRepository;
    private final MajorSubjectRepository majorSubjectRepository;

    @Transactional
    public void update(String studentId, AdminStudentUpdateRequest request, String adminUserId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new NoSuchElementException("Student not found: " + studentId));
        User user = student.getUser();
        List<String> changed = new ArrayList<>();

        // Full name (stored on the login account)
        if (request.getFullName() != null) {
            String name = request.getFullName().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Full name cannot be empty");
            }
            if (!name.equals(user.getName())) {
                user.setName(name);
                changed.add("name");
            }
        }

        // Father's name ("" removes it)
        if (request.getFatherName() != null) {
            String father = request.getFatherName().trim();
            String value = father.isEmpty() ? null : father;
            if (value == null ? student.getFatherName() != null : !value.equals(student.getFatherName())) {
                student.setFatherName(value);
                changed.add("fatherName");
            }
        }

        // Mobile number: must not belong to another account (it is also used to log in)
        if (request.getMobileNo() != null) {
            String mobile = request.getMobileNo().trim();
            if (!mobile.equals(user.getMobileNo())) {
                if (userRepository.existsByMobileNoAndIdNot(mobile, user.getId())) {
                    throw new DuplicateResourceException("This mobile number is already registered to another account");
                }
                user.setMobileNo(mobile);
                changed.add("mobileNo");
            }
        }

        // Major subject: id and the copied name together
        if (request.getMajorSubjectId() != null) {
            MajorSubject subject = majorSubjectRepository.findById(request.getMajorSubjectId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Selected major subject does not exist: " + request.getMajorSubjectId()));
            if (!subject.getId().equals(student.getMajorSubjectId()) || !subject.getName().equals(student.getMajorSubject())) {
                student.setMajorSubjectId(subject.getId());
                student.setMajorSubject(subject.getName());
                changed.add("majorSubject");
            }
        }

        if (changed.isEmpty()) {
            return; // nothing new: no save, updated_at/updated_by stay as they were
        }
        user.setUpdatedBy(adminUserId);
        student.setUpdatedBy(adminUserId);
        userRepository.save(user);
        studentRepository.save(student);
        log.info("Admin {} updated student {}: {}", adminUserId, studentId, changed);
    }
}