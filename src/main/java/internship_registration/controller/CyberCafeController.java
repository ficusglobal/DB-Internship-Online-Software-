package internship_registration.controller;

import internship_registration.dto.CafeCashOverviewResponse;
import internship_registration.dto.CafeCashPaymentRequest;
import internship_registration.dto.CashPaymentResponse;
import internship_registration.dto.CyberCafeSummaryResponse;
import internship_registration.service.CashPaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import internship_registration.dto.PageResponse;
import internship_registration.dto.StudentListFilter;
import internship_registration.dto.StudentListItemResponse;
import internship_registration.service.AdminStudentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/cyber-cafe")
@RequiredArgsConstructor
public class CyberCafeController {

    private final AdminStudentService studentListService;
    private final CashPaymentService cashPaymentService;

    @GetMapping("/summary")
    public ResponseEntity<CyberCafeSummaryResponse> summary(Authentication authentication) {
        return ResponseEntity.ok(studentListService.cafeSummary(authentication.getName()));
    }

    // Approved cafe with cash permission takes cash for one of its own students. Body (optional): { "note": "..." }
    // Amount, date and receipt number are set by the server.
    @PostMapping("/registrations/{registrationId}/cash-payment")
    public ResponseEntity<CashPaymentResponse> acceptCash(@PathVariable String registrationId,
                                                          @Valid @RequestBody(required = false) CafeCashPaymentRequest request,
                                                          Authentication authentication, HttpServletRequest http) {
        return ResponseEntity.ok(cashPaymentService.acceptCashByCafe(registrationId,
                request != null ? request.getNote() : null, authentication.getName(), http.getRemoteAddr()));
    }

    // The cafe's cash permission, limit, cash it still holds, and its cash payments
    @GetMapping("/payments")
    public ResponseEntity<CafeCashOverviewResponse> payments(Authentication authentication) {
        return ResponseEntity.ok(cashPaymentService.cafeOverview(authentication.getName()));
    }

    @GetMapping("/students")
    public ResponseEntity<PageResponse<StudentListItemResponse>> students(
            @ModelAttribute StudentListFilter filter, Authentication authentication) {
        return ResponseEntity.ok(studentListService.cafeStudents(authentication.getName(), filter));
    }
}