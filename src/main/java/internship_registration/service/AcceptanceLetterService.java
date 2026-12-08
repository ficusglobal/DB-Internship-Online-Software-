package internship_registration.service;

import internship_registration.dto.AcceptanceLetterResponse;
import internship_registration.dto.LetterVerificationResponse;
import internship_registration.entity.College;
import internship_registration.entity.InternshipBatch;
import internship_registration.entity.InternshipCourse;
import internship_registration.entity.InternshipRegistration;
import internship_registration.entity.Student;
import internship_registration.entity.StudentAcceptanceLetter;
import internship_registration.entity.University;
import internship_registration.entity.User;
import internship_registration.entity.enums.Department;
import internship_registration.entity.enums.RegistrationStatus;
import internship_registration.repository.CollegeRepository;
import internship_registration.repository.InternshipBatchRepository;
import internship_registration.repository.InternshipRegistrationRepository;
import internship_registration.repository.StudentAcceptanceLetterRepository;
import internship_registration.repository.StudentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class AcceptanceLetterService {

    // Letter number looks like: FG/<COLLEGE_CODE>/<COURSE_CODE>/<SESSION>/<SERIAL>   e.g. FG/GPM/AI101/2024-2027/1
    // The serial starts at 1 for every college + internship course (+ session) and goes up by one for each new
    // letter: college A / course A -> 1, 2, 3 ...; college B / course A -> 1, 2 ...; college A / course B -> 1 ...
    // Letters made before the course code was added keep their old number FG/<COLLEGE_CODE>/<SESSION>/<SERIAL>.
    private static final String LETTER_PREFIX = "FG";
    // 0 = no zero padding (1, 2, 3 ...). Set to 3 for 001, 002 ... or 4 for 0001, 0002 ...
    private static final int SERIAL_PADDING = 0;
    private static final int MAX_COLLEGE_CODE_LENGTH = 30;   // column is VARCHAR(30)
    private static final int MAX_COURSE_CODE_LENGTH = 50;    // column is VARCHAR(50)
    private static final int MAX_SESSION_LENGTH = 20;        // column is VARCHAR(20)
    private static final int MAX_ALLOCATION_ATTEMPTS = 5;

    // Letter is only issued once payment is confirmed
    private static final Set<RegistrationStatus> ELIGIBLE_STATUSES =
            EnumSet.of(RegistrationStatus.ENROLLED, RegistrationStatus.IN_PROGRESS, RegistrationStatus.COMPLETED);

    private final StudentAcceptanceLetterRepository letterRepository;
    private final InternshipRegistrationRepository registrationRepository;
    private final CollegeRepository collegeRepository;
    private final InternshipBatchRepository batchRepository;
    private final StudentRepository studentRepository;
    private final PlatformTransactionManager transactionManager;

    // QR code on the letter = this FRONTEND page address + the letter's verification code.
    // The frontend page reads the code from its URL and calls GET /api/public/acceptance-letters/verify/{code}.
    @Value("${app.letter.verify-base-url:http://localhost:3000/verify-letter/}")
    private String verifyBaseUrl;

    // QR page shows the full mobile number only when this is true; otherwise 98******10
    @Value("${app.letter.verify.show-full-mobile:false}")
    private boolean showFullMobileOnVerify;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final java.util.regex.Pattern CODE_PATTERN = java.util.regex.Pattern.compile("^[a-f0-9]{32}$");

    /** Idempotent: returns the existing letter if one was already generated. */
    public AcceptanceLetterResponse generate(String registrationId, String callerUserId, boolean callerIsAdmin) {
        InternshipRegistration registration = loadAuthorizedRegistration(registrationId, callerUserId, callerIsAdmin);

        Optional<StudentAcceptanceLetter> existing = letterRepository.findByRegistrationId(registrationId);
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }

        if (!ELIGIBLE_STATUSES.contains(registration.getStatus())) {
            throw new IllegalArgumentException(
                    "Acceptance letter can be generated only after payment is confirmed (current status: "
                            + registration.getStatus() + ")");
        }

        Student student = registration.getStudent();
        College college = collegeRepository.findById(student.getCollegeId())
                .orElseThrow(() -> new NoSuchElementException("College not found for this student"));

        String collegeCode = college.getCode();
        String session = student.getAcademicSession();
        if (collegeCode == null || collegeCode.isBlank()) {
            throw new IllegalArgumentException("College code is not configured for " + college.getName());
        }
        collegeCode = collegeCode.trim();
        session = session.trim();
        if (collegeCode.length() > MAX_COLLEGE_CODE_LENGTH) {
            throw new IllegalArgumentException("College code is longer than " + MAX_COLLEGE_CODE_LENGTH + " characters");
        }

        // Internship course code (from the registration's batch) is part of the letter number
        InternshipBatch batch = batchRepository.findById(registration.getBatchId())
                .orElseThrow(() -> new NoSuchElementException("Batch not found for this registration"));
        InternshipCourse course = batch.getCourse();
        String courseCode = course != null ? course.getCode() : null;
        if (courseCode == null || courseCode.isBlank()) {
            throw new IllegalArgumentException("Course code is not configured for the course of batch "
                    + batch.getBatchName());
        }
        courseCode = courseCode.trim();
        if (courseCode.length() > MAX_COURSE_CODE_LENGTH) {
            throw new IllegalArgumentException("Course code is longer than " + MAX_COURSE_CODE_LENGTH + " characters");
        }
        // "/" separates the parts of the letter number, so it can't be inside a code
        if (collegeCode.contains("/") || courseCode.contains("/") || session.contains("/")) {
            throw new IllegalArgumentException("College code, course code and academic session must not contain '/'");
        }
        if (session.length() > MAX_SESSION_LENGTH) {
            throw new IllegalArgumentException("Academic session is longer than " + MAX_SESSION_LENGTH + " characters");
        }

        final String code = collegeCode;
        final String course_ = courseCode;
        final String acadSession = session;
        // The college row is locked while the number is chosen, so letters of the same college are numbered one
        // at a time (before, 10 letters at the same moment could run out of retries and fail). READ COMMITTED lets
        // the max() below see letters that other requests saved a moment earlier.
        final Integer collegeId = college.getId();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        // With the college lock two requests can't pick the same number; the unique key and this retry remain
        // only as a safety net.
        for (int attempt = 1; attempt <= MAX_ALLOCATION_ATTEMPTS; attempt++) {
            try {
                StudentAcceptanceLetter saved = tx.execute(status -> {
                    collegeRepository.findByIdForUpdate(collegeId);
                    return allocate(registrationId, code, course_, acadSession);
                });
                return toResponse(saved);
            } catch (DataIntegrityViolationException e) {
                log.warn("Letter number collision for {}/{}/{} (attempt {})", code, course_, acadSession, attempt);
                Optional<StudentAcceptanceLetter> created = letterRepository.findByRegistrationId(registrationId);
                if (created.isPresent()) {
                    return toResponse(created.get()); // a parallel request already made this letter
                }
            }
        }
        throw new IllegalStateException("Could not allocate an acceptance letter number. Please retry.");
    }

    public AcceptanceLetterResponse getByRegistration(String registrationId, String callerUserId, boolean callerIsAdmin) {
        loadAuthorizedRegistration(registrationId, callerUserId, callerIsAdmin);
        return letterRepository.findByRegistrationId(registrationId)
                .map(this::toResponse)
                .orElseThrow(() -> new NoSuchElementException("Acceptance letter has not been generated yet"));
    }

    /** Letter for the logged-in student's latest registration. */
    public AcceptanceLetterResponse getMine(String callerUserId) {
        Student student = studentRepository.findByUser_Id(callerUserId)
                .orElseThrow(() -> new NoSuchElementException("Student profile not found"));
        InternshipRegistration registration = registrationRepository
                .findFirstByStudent_IdOrderByCreatedAtDesc(student.getId())
                .orElseThrow(() -> new NoSuchElementException("No internship registration found"));
        return letterRepository.findByRegistrationId(registration.getId())
                .map(this::toResponse)
                .orElseThrow(() -> new NoSuchElementException("Acceptance letter has not been generated yet"));
    }

    public List<AcceptanceLetterResponse> search(String collegeCode, String courseCode, String academicSession) {
        String code = (collegeCode == null || collegeCode.isBlank()) ? null : collegeCode.trim();
        String course = (courseCode == null || courseCode.isBlank()) ? null : courseCode.trim();
        String session = (academicSession == null || academicSession.isBlank()) ? null : academicSession.trim();
        return letterRepository.search(code, course, session).stream().map(this::toResponse).toList();
    }

    /**
     * Public QR check: what a college sees after scanning the letter.
     * Unknown or badly formed code -> NoSuchElementException (404).
     */
    public LetterVerificationResponse verify(String code) {
        String c = code == null ? "" : code.trim().toLowerCase(java.util.Locale.ROOT);
        if (!CODE_PATTERN.matcher(c).matches()) {
            throw new NoSuchElementException("This QR code is not valid");
        }
        StudentAcceptanceLetter l = letterRepository.findByVerificationCode(c)
                .orElseThrow(() -> new NoSuchElementException("This QR code is not valid"));

        AcceptanceLetterResponse d = toResponse(l);
        InternshipRegistration reg = registrationRepository.findById(l.getRegistrationId()).orElse(null);
        boolean active = reg != null && ELIGIBLE_STATUSES.contains(reg.getStatus());

        return LetterVerificationResponse.builder()
                .valid(active)
                .status(active ? "VALID" : "CANCELLED")
                .message(active
                        ? "This acceptance letter is genuine and was issued by Ficus Global."
                        : "This acceptance letter was issued but the internship registration is no longer active.")
                .letterNumber(d.getLetterNumber())
                .issuedAt(d.getGeneratedAt())
                .studentName(d.getStudentName())
                .photoUrl(d.isHasPhoto() ? StudentPhotoService.publicPhotoPath(c) : null)
                .mobileNo(showFullMobileOnVerify ? d.getMobileNo() : maskMobile(d.getMobileNo()))
                .fatherName(d.getFatherName())
                .gender(d.getGender())
                .registrationNumber(d.getStudentRegistrationNumber())
                .collegeRollNumber(d.getCollegeRollNumber())
                .degree(d.getDegree())
                .department(d.getDepartment())
                .semester(d.getSemester())
                .academicSession(d.getAcademicSession())
                .majorSubject(d.getMajorSubject())
                .collegeName(d.getCollegeName())
                .collegeCode(d.getCollegeCode())
                .district(d.getDistrict())
                .universityName(d.getUniversityName())
                .courseName(d.getCourseName())
                .batchName(d.getBatchName())
                .startDate(d.getBatchStartDate())
                .endDate(d.getBatchEndDate())
                .durationDays(durationDays(d.getBatchStartDate(), d.getBatchEndDate()))
                .theoryDurationHours(d.getTheoryDurationHours())
                .practicalDurationHours(d.getPracticalDurationHours())
                .reportPreparationHours(d.getReportPreparationHours())
                .totalDurationHours(d.getTotalDurationHours())
                .internshipStatus(d.getRegistrationStatus())
                .build();
    }

    // ------------------------------------------------------------------ INTERNALS

    private static boolean hasPhoto(Student s) {
        return s != null && s.getPhotoUrl() != null && !s.getPhotoUrl().isBlank();
    }

    /** 9876543210 -> 98******10 */
    private static String maskMobile(String mobile) {
        if (mobile == null || mobile.isBlank()) {
            return null;
        }
        String m = mobile.trim();
        if (m.length() <= 4) {
            return "*".repeat(m.length());
        }
        return m.substring(0, 2) + "*".repeat(m.length() - 4) + m.substring(m.length() - 2);
    }

    /** Both days counted: 26 Oct to 30 Oct = 5 days. */
    private static Long durationDays(java.time.LocalDate from, java.time.LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) {
            return null;
        }
        return java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1;
    }

    /** 128 random bits as 32 hex characters: impossible to guess. */
    private static String newVerificationCode() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** Letters made before the QR feature get their code the first time they are opened. */
    private String ensureVerificationCode(StudentAcceptanceLetter l) {
        if (l.getVerificationCode() != null) {
            return l.getVerificationCode();
        }
        letterRepository.setVerificationCodeIfMissing(l.getId(), newVerificationCode());
        String code = letterRepository.findById(l.getId())
                .map(StudentAcceptanceLetter::getVerificationCode)
                .orElse(null);
        l.setVerificationCode(code);
        return code;
    }

    private String verificationUrl(String code) {
        if (code == null) {
            return null;
        }
        String base = verifyBaseUrl.trim();
        return base.endsWith("/") ? base + code : base + "/" + code;
    }

    private StudentAcceptanceLetter allocate(String registrationId, String collegeCode, String courseCode,
                                             String session) {
        Optional<StudentAcceptanceLetter> existing = letterRepository.findByRegistrationId(registrationId);
        if (existing.isPresent()) {
            return existing.get(); // a letter already made keeps its number (old or new format)
        }
        // Next serial for this college + course + session. The caller holds the college lock, so no other request
        // is choosing a number for this college right now; the unique key
        // (college_code, course_code, academic_session, sequence_number) is the last safety net.
        int next = letterRepository.findMaxSequence(collegeCode, courseCode, session) + 1;
        String serial = SERIAL_PADDING > 0
                ? String.format("%0" + SERIAL_PADDING + "d", next)
                : String.valueOf(next);
        String letterNumber = LETTER_PREFIX + "/" + collegeCode + "/" + courseCode + "/" + session + "/" + serial;

        return letterRepository.save(StudentAcceptanceLetter.builder()
                .registrationId(registrationId)
                .collegeCode(collegeCode)
                .courseCode(courseCode)
                .academicSession(session)
                .sequenceNumber(next)
                .letterNumber(letterNumber)
                .verificationCode(newVerificationCode())
                .build());
    }

    /** Owner student, the cyber cafe that registered them, or an admin. */
    private InternshipRegistration loadAuthorizedRegistration(String registrationId, String callerUserId, boolean admin) {
        InternshipRegistration registration = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new NoSuchElementException("Registration not found: " + registrationId));

        if (admin) {
            return registration;
        }
        boolean isOwner = registration.getStudent() != null
                && registration.getStudent().getUser() != null
                && callerUserId.equals(registration.getStudent().getUser().getId());
        boolean isRegisteringCafe = registration.getCyberCafe() != null
                && registration.getCyberCafe().getUser() != null
                && callerUserId.equals(registration.getCyberCafe().getUser().getId());

        if (!isOwner && !isRegisteringCafe) {
            throw new AccessDeniedException("You do not have access to this registration");
        }
        return registration;
    }

    /** Builds the full letter data: letter + student + college + university + batch + course. */
    private AcceptanceLetterResponse toResponse(StudentAcceptanceLetter l) {
        String code = ensureVerificationCode(l);
        InternshipRegistration reg = registrationRepository.findById(l.getRegistrationId()).orElse(null);
        Student student = reg != null ? reg.getStudent() : null;
        User user = student != null ? student.getUser() : null;

        College college = (student != null && student.getCollegeId() != null)
                ? collegeRepository.findById(student.getCollegeId()).orElse(null) : null;
        University university = college != null ? college.getUniversity() : null;

        InternshipBatch batch = (reg != null && reg.getBatchId() != null)
                ? batchRepository.findById(reg.getBatchId()).orElse(null) : null;
        InternshipCourse course = batch != null ? batch.getCourse() : null;

        return AcceptanceLetterResponse.builder()
                // letter
                .id(l.getId())
                .letterNumber(l.getLetterNumber())
                .sequenceNumber(l.getSequenceNumber())
                .generatedAt(l.getGeneratedAt())
                .verificationCode(code)
                .verificationUrl(verificationUrl(code))
                // student
                .registrationId(l.getRegistrationId())
                .studentId(student != null ? student.getId() : null)
                .studentName(user != null ? user.getName() : null)
                .hasPhoto(hasPhoto(student))
                .photoUrl(hasPhoto(student) ? StudentPhotoService.photoPath(l.getRegistrationId()) : null)
                .fatherName(student != null ? student.getFatherName() : null)
                .gender(student != null && student.getGender() != null ? student.getGender().name() : null)
                .email(user != null ? user.getEmail() : null)
                .mobileNo(user != null ? user.getMobileNo() : null)
                .studentRegistrationNumber(student != null ? student.getRegistrationNumber() : null)
                .collegeRollNumber(student != null ? student.getCollegeRollNumber() : null)
                .degree(student != null ? student.getDegree() : null)
                .department(student != null ? Department.display(student.getDepartment(), student.getDepartmentOther()) : null)
                .semester(student != null ? student.getSemester() : null)
                .majorSubject(student != null ? student.getMajorSubject() : null)
                .academicSession(l.getAcademicSession())
                // college / university
                .collegeCode(l.getCollegeCode())
                .collegeName(college != null ? college.getName() : null)
                .collegeAddress(college != null
                        ? joinNonBlank(college.getAddressLine1(), college.getCity(), college.getState(), college.getPincode())
                        : null)
                .city(college != null ? college.getCity() : null)
                .state(college != null ? college.getState() : null)
                .pincode(college != null ? college.getPincode() : null)
                .district(college != null && college.getDistrict() != null ? college.getDistrict().getName() : null)
                .universityName(university != null ? university.getName() : null)
                .universityCode(university != null ? university.getCode() : null)
                // internship
                .internshipRegistrationNumber(reg != null ? reg.getRegistrationNumber() : null)
                .registrationStatus(reg != null && reg.getStatus() != null ? reg.getStatus().name() : null)
                .batchName(batch != null ? batch.getBatchName() : null)
                .batchStartDate(batch != null ? batch.getStartDate() : null)
                .batchEndDate(batch != null ? batch.getEndDate() : null)
                .courseName(course != null ? course.getName() : null)
                .courseCode(course != null ? course.getCode() : null)
                .theoryDurationHours(course != null ? course.getTheoryDurationHours() : null)
                .practicalDurationHours(course != null ? course.getPracticalDurationHours() : null)
                .reportPreparationHours(course != null ? course.getReportPreparationHours() : null)
                .totalDurationHours(course != null ? course.getTotalDurationHours() : null)
                .build();
    }

    private String joinNonBlank(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(part.trim());
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }
}