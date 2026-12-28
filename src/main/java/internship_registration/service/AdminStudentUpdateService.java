package internship_registration.service;

import internship_registration.dto.AdminStudentEmailRequest;
import internship_registration.dto.AdminStudentUpdateRequest;
import internship_registration.entity.InternshipBatch;
import internship_registration.entity.InternshipRegistration;
import internship_registration.entity.MajorSubject;
import internship_registration.entity.Student;
import internship_registration.entity.User;
import internship_registration.exception.DuplicateResourceException;
import internship_registration.repository.InternshipBatchRepository;
import internship_registration.repository.InternshipRegistrationRepository;
import internship_registration.repository.MajorSubjectRepository;
import internship_registration.repository.StudentRepository;
import internship_registration.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Locale;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Super admin corrects a student's details: full name, father's name, mobile number, major subject,
 * college roll no. and registration date.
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
    private final EmailService emailService;
    private final InternshipRegistrationRepository registrationRepository;
    private final InternshipBatchRepository batchRepository;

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

        // Email (fixes a wrongly typed address): not used by another account, saved in lower case.
        // The super admin confirmed it with the student, so it counts as verified.
        if (request.getEmail() != null && !request.getEmail().isBlank()) {
            String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
            if (!email.equalsIgnoreCase(user.getEmail())) {
                if (userRepository.existsByEmailIgnoreCaseAndIdNot(email, user.getId())) {
                    throw new DuplicateResourceException("This email is already registered to another account");
                }
                user.setEmail(email);
                user.setEmailVerified(true);
                changed.add("email");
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

        // College roll no.: unique inside the student's college ("" removes it)
        if (request.getCollegeRollNumber() != null) {
            String roll = request.getCollegeRollNumber().trim();
            String value = roll.isEmpty() ? null : roll;
            if (value == null ? student.getCollegeRollNumber() != null : !value.equals(student.getCollegeRollNumber())) {
                if (value != null && studentRepository.existsByCollegeIdAndCollegeRollNumberAndIdNot(
                        student.getCollegeId(), value, student.getId())) {
                    throw new DuplicateResourceException("This roll number is already used by another student of the same college");
                }
                student.setCollegeRollNumber(value);
                changed.add("collegeRollNumber");
            }
        }

        // Registration date (on the student's latest internship registration)
        InternshipRegistration registration = null;
        if (request.getRegistrationDate() != null) {
            registration = registrationRepository.findFirstByStudent_IdOrderByCreatedAtDesc(student.getId())
                    .orElseThrow(() -> new IllegalArgumentException("This student has no internship registration"));
            LocalDate date = request.getRegistrationDate();
            InternshipBatch batch = batchRepository.findById(registration.getBatchId())
                    .orElseThrow(() -> new IllegalArgumentException("The student's batch no longer exists"));
            LocalDateTime current = registration.getRegisteredAt() != null ? registration.getRegisteredAt() : registration.getCreatedAt();
            if (current == null || !date.equals(current.toLocalDate())) {
                registration.setRegisteredAt(BatchRegistrationRules.registrationTimeInWindow(batch, date));
                registration.setUpdatedBy(adminUserId);
                changed.add("registrationDate");
            } else {
                registration = null; // same day: nothing to save
            }
        }

        if (changed.isEmpty()) {
            return; // nothing new: no save, updated_at/updated_by stay as they were
        }
        user.setUpdatedBy(adminUserId);
        student.setUpdatedBy(adminUserId);
        userRepository.save(user);
        studentRepository.save(student);
        if (registration != null) {
            registrationRepository.save(registration);
        }
        log.info("Admin {} updated student {}: {}", adminUserId, studentId, changed);
    }

    /** Sends the super admin's message to the student's email now; returns a short confirmation. */
    @Transactional(readOnly = true)
    public String emailStudent(String studentId, AdminStudentEmailRequest request, String adminUserId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new NoSuchElementException("Student not found: " + studentId));
        User user = student.getUser();
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
            throw new IllegalArgumentException("This student has no email address");
        }
        String body = "Dear " + user.getName() + ",\n\n" + request.getMessage().trim()
                + "\n\nRegards,\nFicus Internship Portal";
        emailService.sendNow(user.getEmail(), request.getSubject().trim(), body);
        log.info("Admin {} emailed student {}", adminUserId, studentId);
        return "Email sent to " + user.getEmail();
    }
}