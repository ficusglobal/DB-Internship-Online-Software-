package internship_registration.service;

import internship_registration.dto.*;
import internship_registration.entity.*;
import internship_registration.entity.enums.DegreeLevel;
import internship_registration.entity.enums.Department;
import internship_registration.entity.enums.Gender;
import internship_registration.entity.enums.RegistrationStatus;
import internship_registration.entity.enums.Role;
import internship_registration.repository.*;
import internship_registration.security.JwtService;
import internship_registration.security.LoginAttemptService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import internship_registration.exception.DuplicateResourceException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final CyberCafeRepository cyberCafeRepository;
    private final StudentRepository studentRepository;
    private final InternshipRegistrationRepository internshipRegistrationRepository;
    private final InternshipBatchRepository internshipBatchRepository;
    private final CollegeRepository collegeRepository;
    private final AcademicSessionRepository academicSessionRepository;
    private final MajorSubjectRepository majorSubjectRepository;
    private final RegistrationCheckService registrationCheckService;
    private final RegistrationEmailVerificationService emailVerificationService;
    private final BatchRegistrationRules batchRegistrationRules;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptService loginAttemptService;

    // Student registration email OTP switch (cyber cafe account sign-up always needs OTP)
    @Value("${app.registration.email-otp-required:true}")
    private boolean emailOtpRequired;

    // --- UNIVERSAL LOGIN ---
    @Transactional
    public AuthResponse login(LoginRequest request, String ip) {
        if (request.getEmailOrMobile() == null || request.getEmailOrMobile().isBlank()
                || request.getPassword() == null || request.getPassword().isBlank()) {
            throw new IllegalArgumentException("Email/mobile and password are required");
        }

        String identifier = request.getEmailOrMobile().trim();
        loginAttemptService.checkAllowed(identifier, ip);

        // One account per email (any letter case) and one per mobile number.
        // Same error for "no such user" and "wrong password" so accounts can't be probed
        User user = userRepository.findFirstByEmailIgnoreCaseOrMobileNo(identifier, identifier).orElse(null);

        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            loginAttemptService.loginFailed(identifier, ip);
            throw new BadCredentialsException("Invalid credentials");
        }
        loginAttemptService.loginSucceeded(identifier, ip);

        if (!user.isActive()) {
            throw new RuntimeException("Your account is disabled. Please contact support.");
        }

        user.setLastLogin(LocalDateTime.now());
        userRepository.save(user);

        AuthResponse response = generateAuthResponse(user);

        // Cyber cafe: tell the frontend whether a super admin has approved it yet
        if (user.getRole() == Role.CYBER_CAFE) {
            cyberCafeRepository.findByUserId(user.getId())
                    .ifPresent(cafe -> response.setCyberCafeVerified(Boolean.TRUE.equals(cafe.getIsVerified())));
        }

        // Student: also return the latest registration, so the frontend doesn't need a second call
        if (user.getRole() == Role.STUDENT) {
            studentRepository.findByUser_Id(user.getId()).ifPresent(student -> {
                response.setStudentId(student.getId());
                internshipRegistrationRepository.findFirstByStudent_IdOrderByCreatedAtDesc(student.getId())
                        .ifPresent(reg -> {
                            response.setRegistrationId(reg.getId());
                            response.setRegistrationStatus(reg.getStatus() != null ? reg.getStatus().name() : null);
                        });
            });
        }
        return response;
    }


    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AuthResponse registerStudent(StudentRegistrationRequest request) {
        InternshipRegistration registration = createStudentRegistration(request, false, null);
        // The frontend needs these right away for consent upload, payment and the letter
        AuthResponse response = generateAuthResponse(registration.getStudent().getUser());
        response.setStudentId(registration.getStudent().getId());
        response.setRegistrationId(registration.getId());
        response.setRegistrationStatus(registration.getStatus().name());
        return response;
    }

    /**
     * Super admin late registration: exactly the student form (email OTP included), but the batch may be closed
     * or past its registration dates (it must still be active and not full), and the registration date is a day
     * inside the batch's registration window (default: its last day). No login token is returned.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InternshipRegistration registerStudentByAdmin(StudentRegistrationRequest request, LocalDate registrationDate) {
        return createStudentRegistration(request, true, registrationDate);
    }

    private InternshipRegistration createStudentRegistration(StudentRegistrationRequest request, boolean byAdmin,
                                                             LocalDate registrationDate) {
        // 1. Basic checks
        if (isBlank(request.getFullName())) {
            throw new IllegalArgumentException("Full name is required");
        }
        checkPassword(request.getPassword());
        if (!request.getPassword().equals(request.getConfirmPassword())) {
            throw new IllegalArgumentException("Passwords do not match");
        }
        if (request.getTermsAccepted() == null || !request.getTermsAccepted()) {
            throw new IllegalArgumentException("You must accept the Terms of Service and Privacy Policy");
        }

        // Emails are stored in lower case, so Ravi@Gmail.com and ravi@gmail.com are the same account
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        String mobileNo = request.getMobileNo().trim();
        String registrationNumber = blankToNull(request.getRegistrationNumber());
        if (registrationNumber == null) {
            throw new IllegalArgumentException("Registration number is required");
        }
        registrationNumber = RegistrationCheckService.digitsOnly(registrationNumber, "Registration number");
        String collegeRollNumber = blankToNull(request.getCollegeRollNumber());
        if (collegeRollNumber != null) {
            collegeRollNumber = RegistrationCheckService.digitsOnly(collegeRollNumber, "College roll number");
        }

        Gender gender;
        try {
            gender = Gender.valueOf(request.getGender().trim().toUpperCase());
        } catch (Exception e) {
            throw new IllegalArgumentException("Gender must be MALE, FEMALE or OTHER");
        }

        // 2. College
        if (request.getCollegeId() == null) {
            throw new IllegalArgumentException("College is required");
        }
        College college = collegeRepository.findById(request.getCollegeId())
                .orElseThrow(() -> new IllegalArgumentException("Selected college does not exist"));
        if (!college.isActive()) {
            throw new IllegalArgumentException("Selected college is not open for registration");
        }

        // 3. Degree (UG/PG), department of that degree, semester within the degree's range
        DegreeLevel degree = DegreeLevel.parse(request.getDegree());
        Department department = Department.parse(request.getDepartment());
        if (department.getDegree() != degree) {
            throw new IllegalArgumentException(department.getLabel() + " is not a " + degree.name() + " department");
        }
        // "Others": the student must type the department name
        String departmentOther = null;
        if (department.isOthers()) {
            departmentOther = blankToNull(request.getDepartmentOther());
            if (departmentOther == null) {
                throw new IllegalArgumentException("Please enter your department name");
            }
            if (departmentOther.length() > 150) {
                throw new IllegalArgumentException("Department name can be at most 150 characters");
            }
        }
        Integer semester = request.getSemester();
        if (semester == null || semester < 1 || semester > degree.getMaxSemester()) {
            throw new IllegalArgumentException("Semester must be between 1 and " + degree.getMaxSemester()
                    + " for " + degree.name());
        }

        // 4. Academic session and major subject from their dropdown tables
        if (request.getAcademicSessionId() == null) {
            throw new IllegalArgumentException("Academic session is required");
        }
        AcademicSession session = academicSessionRepository.findById(request.getAcademicSessionId())
                .orElseThrow(() -> new IllegalArgumentException("Selected academic session does not exist"));
        if (!Boolean.TRUE.equals(session.getIsActive())) {
            throw new IllegalArgumentException("Selected academic session is not open for registration");
        }

        if (request.getMajorSubjectId() == null) {
            throw new IllegalArgumentException("Major subject is required");
        }
        MajorSubject subject = majorSubjectRepository.findById(request.getMajorSubjectId())
                .orElseThrow(() -> new IllegalArgumentException("Selected major subject does not exist"));
        if (!Boolean.TRUE.equals(subject.getIsActive())) {
            throw new IllegalArgumentException("Selected major subject is not available");
        }

        // Password hashing is slow on purpose (BCrypt), so do it BEFORE the batch is locked:
        // the lock below makes registrations for the same batch wait for each other.
        String passwordHash = passwordEncoder.encode(request.getPassword());

        // 5. Batch (the fee comes from the batch). The batch row stays locked until this registration is saved,
        //    so the seat check and the insert below happen as one step: the last seat can't be taken twice.
        if (request.getBatchId() == null) {
            throw new IllegalArgumentException("Internship batch is required");
        }
        InternshipBatch batch = internshipBatchRepository.findByIdForUpdate(request.getBatchId())
                .orElseThrow(() -> new IllegalArgumentException("Selected batch does not exist"));
        // Students/cafes: active, status OPEN, inside the registration dates, and not full.
        // Super admin: active and not full (closed batches and past dates allowed).
        if (byAdmin) {
            batchRegistrationRules.assertOpenForAdminRegistration(batch);
        } else {
            batchRegistrationRules.assertOpenForRegistration(batch);
        }
        LocalDateTime registeredAt = byAdmin
                ? BatchRegistrationRules.registrationTimeInWindow(batch, registrationDate)
                : LocalDateTime.now();
        // College fee (colleges.special_fee) if the college has one, otherwise the batch fee
        BigDecimal batchFee = college.getSpecialFee() != null ? college.getSpecialFee() : batch.getFee();

        // 6. Nothing may be registered already: email, mobile, registration no., roll no. in this college (HTTP 409)
        registrationCheckService.assertAvailable(email, mobileNo, registrationNumber, collegeRollNumber, college.getId());

        // 7. Email OTP: a token sent is always checked and used up; without one, registration is allowed only
        //    while email OTP is switched off (the email is then saved as not verified)
        boolean emailVerified = false;
        String otpToken = request.getEmailVerificationToken();
        if (otpToken != null && !otpToken.isBlank()) {
            emailVerificationService.consumeToken(otpToken, email);
            emailVerified = true;
        } else if (emailOtpRequired) {
            throw new IllegalArgumentException("Please verify your email with the OTP before registering");
        }

        // 8. Create login account
        User user = User.builder()
                .name(request.getFullName().trim())
                .email(email)
                .mobileNo(mobileNo)
                .passwordHash(passwordHash)
                .role(Role.STUDENT)
                .isActive(true)
                .emailVerified(emailVerified)
                .build();
        user = userRepository.save(user);

        // 9. Create Student Profile (Strictly Academic Info)
        Student student = Student.builder()
                .user(user)
                .collegeId(college.getId())
                .fatherName(blankToNull(request.getFatherName()))
                .gender(gender)
                .degree(degree.name())
                .department(department.name())
                .departmentOther(departmentOther)
                .semester(semester)
                .academicSessionId(session.getId())
                .academicSession(session.getName())
                .registrationNumber(registrationNumber)
                .collegeRollNumber(collegeRollNumber)
                .majorSubjectId(subject.getId())
                .majorSubject(subject.getName())
                .isActive(true)
                .build();
        student = studentRepository.save(student);

        // 10. Cybercafe Detection
        CyberCafe registeringCafe = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!byAdmin && auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
            String loggedInUserId = auth.getName();
            registeringCafe = cyberCafeRepository.findByUserId(loggedInUserId).orElse(null);
            // A cafe may register students only after a super admin has approved it (HTTP 403).
            // Everything above is rolled back, so no account is left behind.
            if (registeringCafe != null && !Boolean.TRUE.equals(registeringCafe.getIsVerified())) {
                // verifiedAt is set once an admin has decided: then it was refused or suspended, with a reason
                String note = registeringCafe.getVerificationNote();
                throw new AccessDeniedException(registeringCafe.getVerifiedAt() == null
                        ? "Your cyber cafe is waiting for admin approval. You can register students after it is approved."
                        : "Your cyber cafe is not approved to register students."
                        + (note != null && !note.isBlank() ? " Reason: " + note.trim() + (note.trim().endsWith(".") ? "" : ".") : "")
                        + " Please contact the portal team.");
            }
        }

        // 11. Create Internship Registration
        InternshipRegistration registration = InternshipRegistration.builder()
                .student(student)
                .cyberCafe(registeringCafe)
                .batchId(batch.getId())
                .termsAccepted(request.getTermsAccepted())
                .status(RegistrationStatus.REGISTERED)
                .courseFee(batchFee)
                .discountAmount(BigDecimal.ZERO)
                .payableAmount(batchFee)
                .isCertificateProvided(false)
                .registeredAt(registeredAt)
                .build();
        return internshipRegistrationRepository.save(registration);
    }

    // --- CYBER CAFE REGISTRATION ---
    // The email is verified with the OTP BEFORE this call (same endpoints as students). The cafe is created
    // NOT verified: it can log in, but registers students only after a super admin approves it.
    @Transactional
    public AuthResponse registerCyberCafe(CyberCafeRegisterRequest request) {
        checkPassword(request.getPassword());
        if (!request.getPassword().equals(request.getConfirmPassword())) {
            throw new IllegalArgumentException("Passwords do not match");
        }
        // Emails are stored in lower case, the same as for students
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        String mobileNo = request.getMobileNo().trim();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateResourceException("This email is already registered. Please log in instead.");
        }
        if (userRepository.existsByMobileNo(mobileNo)) {
            throw new DuplicateResourceException("This mobile number is already registered");
        }

        // Email must have been verified with the OTP (the one-time token is used up here)
        emailVerificationService.consumeToken(request.getEmailVerificationToken(), email);

        User user = User.builder()
                .name(request.getOwnerName().trim())
                .email(email)
                .mobileNo(mobileNo)
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .role(Role.CYBER_CAFE)
                .isActive(true)
                .emailVerified(true)
                .build();
        user = userRepository.save(user);

        CyberCafe cafe = CyberCafe.builder()
                .user(user)
                .shopName(request.getShopName().trim())
                .ownerName(request.getOwnerName().trim())
                .address(blankToNull(request.getAddress()))
                .isVerified(false)   // waits for super admin approval
                .build();
        cyberCafeRepository.save(cafe);

        AuthResponse response = generateAuthResponse(user);
        response.setCyberCafeVerified(false);
        return response;
    }

    // --- ADMIN CREATION ---
    @Transactional
    public AuthResponse createUniversityAdmin(RegisterRequest request) {

        if (isBlank(request.getFullName()) || isBlank(request.getEmail()) || isBlank(request.getMobileNo())) {
            throw new IllegalArgumentException("Full name, email and mobile number are required");
        }
        checkPassword(request.getPassword());
        // Same lower-case email rule as students and cyber cafes
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        String mobileNo = request.getMobileNo().trim();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateResourceException("Email already registered");
        }
        if (userRepository.existsByMobileNo(mobileNo)) {
            throw new DuplicateResourceException("Mobile number already registered");
        }

        User user = User.builder()
                .name(request.getFullName().trim())
                .email(email)
                .mobileNo(mobileNo)
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .role(Role.UNIVERSITY_ADMIN)
                .isActive(true)
                .build();

        userRepository.save(user);

        return generateAuthResponse(user);
    }

    /** Same rule as password reset: 8 to 72 characters (BCrypt reads at most 72 bytes). */
    private void checkPassword(String password) {
        if (password == null || password.length() < 8 || password.length() > 72) {
            throw new IllegalArgumentException("Password must be 8 to 72 characters");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private AuthResponse generateAuthResponse(User user) {
        org.springframework.security.core.userdetails.UserDetails userDetails =
                new org.springframework.security.core.userdetails.User(
                        user.getId(),
                        user.getPasswordHash(),
                        Collections.singletonList(new SimpleGrantedAuthority(user.getRole().name()))
                );
        String jwtToken = jwtService.generateToken(userDetails);
        return AuthResponse.builder()
                .token(jwtToken)
                .userId(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole())
                .build();
    }
}