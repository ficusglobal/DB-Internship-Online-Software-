package internship_registration.controller;

import internship_registration.dto.AdminStudentEmailRequest;
import internship_registration.dto.AdminStudentRegistrationRequest;
import internship_registration.entity.InternshipRegistration;
import internship_registration.service.AuthService;
import internship_registration.dto.AdminStudentUpdateRequest;
import internship_registration.dto.MessageResponse;
import internship_registration.dto.CyberCafeInfoResponse;
import internship_registration.dto.CyberCafeOverviewResponse;
import internship_registration.dto.CyberCafeVerificationRequest;
import internship_registration.dto.PageResponse;
import internship_registration.dto.StudentListFilter;
import internship_registration.dto.StudentListItemResponse;
import internship_registration.dto.StudentProfileDetailsResponse;
import internship_registration.service.AdminStudentService;
import internship_registration.service.AdminStudentUpdateService;
import internship_registration.service.StudentService;
import internship_registration.service.CyberCafeVerificationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Everything here needs SUPER_ADMIN (SecurityConfig: /api/admin/**). */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminStudentController {

    private final AdminStudentService adminStudentService;
    private final CyberCafeVerificationService cyberCafeVerificationService;
    private final AdminStudentUpdateService adminStudentUpdateService;
    private final StudentService studentService;
    private final AuthService authService;

    // Filters include majorSubjectId and a registration date range, e.g.
    // /api/admin/students?majorSubjectId=7&fromDate=2026-11-01&toDate=2026-11-30
    @GetMapping("/students")
    public ResponseEntity<PageResponse<StudentListItemResponse>> list(@ModelAttribute StudentListFilter filter) {
        return ResponseEntity.ok(adminStudentService.list(filter));
    }

    // Correct a student's details. Body (send only what changes):
    // { "fullName": "...", "fatherName": "...", "mobileNo": "9876543210", "email": "new@gmail.com", "majorSubjectId": 7,
    //   "collegeRollNumber": "1246", "registrationDate": "2026-12-22" }
    // Returns the student's full details after the change.
    @PatchMapping("/students/{studentId}")
    public ResponseEntity<StudentProfileDetailsResponse> updateStudent(
            @PathVariable String studentId,
            @Valid @RequestBody AdminStudentUpdateRequest request,
            Authentication authentication) {
        adminStudentUpdateService.update(studentId, request, authentication.getName());
        return ResponseEntity.ok(studentService.getStudentDetails(studentId));
    }

    // Late registration: the student form (with emailVerificationToken from the OTP), also into a batch whose
    // registration has closed, plus optional "registrationDate" inside the batch's registration dates
    // (empty = last registration day). Returns the new student's details (no login token).
    @PostMapping("/students/register")
    public ResponseEntity<StudentProfileDetailsResponse> registerStudent(
            @Valid @RequestBody AdminStudentRegistrationRequest request) {
        InternshipRegistration registration = authService.registerStudentByAdmin(request, request.getRegistrationDate());
        return ResponseEntity.ok(studentService.getStudentDetails(registration.getStudent().getId()));
    }

    // Email one student, e.g. to ask them to correct a wrongly filled form. Body: { "subject": "...", "message": "..." }
    // Sent at once: if the mail server refuses, the call fails with the reason (nothing is sent).
    @PostMapping("/students/{studentId}/email")
    public ResponseEntity<MessageResponse> emailStudent(
            @PathVariable String studentId,
            @Valid @RequestBody AdminStudentEmailRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(new MessageResponse(
                adminStudentUpdateService.emailStudent(studentId, request, authentication.getName())));
    }

    // ?verified=false lists cafes waiting for approval (or suspended); ?verified=true approved ones
    @GetMapping("/cyber-cafes")
    public ResponseEntity<List<CyberCafeInfoResponse>> cyberCafes(@RequestParam(required = false) String search,
                                                                  @RequestParam(required = false) Boolean verified) {
        return ResponseEntity.ok(adminStudentService.listCyberCafes(search, verified));
    }

    @GetMapping("/cyber-cafes/summary")
    public ResponseEntity<CyberCafeOverviewResponse> cyberCafeSummary() {
        return ResponseEntity.ok(adminStudentService.cyberCafeOverview());
    }

    @GetMapping("/cyber-cafes/{id}")
    public ResponseEntity<CyberCafeInfoResponse> cyberCafe(@PathVariable String id) {
        return ResponseEntity.ok(adminStudentService.cyberCafeDetails(id));
    }

    // Approve a cyber cafe: it can register students from now on. Body optional: { "note": "..." }
    @PutMapping("/cyber-cafes/{id}/verify")
    public ResponseEntity<CyberCafeInfoResponse> verifyCyberCafe(
            @PathVariable String id,
            @Valid @RequestBody(required = false) CyberCafeVerificationRequest request,
            Authentication authentication) {
        cyberCafeVerificationService.verify(id, authentication.getName(), request != null ? request.getNote() : null);
        return ResponseEntity.ok(adminStudentService.cyberCafeDetails(id));
    }

    // Don't approve / suspend a cyber cafe: it can't register new students. Body: { "note": "reason for the cafe" }
    @PutMapping("/cyber-cafes/{id}/unverify")
    public ResponseEntity<CyberCafeInfoResponse> unverifyCyberCafe(
            @PathVariable String id,
            @Valid @RequestBody(required = false) CyberCafeVerificationRequest request,
            Authentication authentication) {
        cyberCafeVerificationService.unverify(id, authentication.getName(), request != null ? request.getNote() : null);
        return ResponseEntity.ok(adminStudentService.cyberCafeDetails(id));
    }
}