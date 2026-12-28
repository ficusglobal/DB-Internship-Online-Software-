package internship_registration.controller;

import internship_registration.dto.CafeCashPermissionRequest;
import internship_registration.dto.CafeSettleRequest;
import internship_registration.dto.CafeSettleResponse;
import internship_registration.dto.CashPaymentRequest;
import internship_registration.dto.CashPaymentResponse;
import internship_registration.dto.MessageResponse;
import internship_registration.dto.PaymentCancelRequest;
import internship_registration.repository.PaymentRepository;
import internship_registration.service.CashPaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Cash payments managed by the super admin: SUPER_ADMIN only (SecurityConfig URL rule /api/admin/**). */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminPaymentController {

    private final CashPaymentService cashPaymentService;

    // Super admin takes cash for an unpaid registration. Body (all optional):
    // { "receiptNumber": "B12-0457", "paidDate": "2026-12-20", "note": "Paid at office" }
    @PostMapping("/registrations/{registrationId}/cash-payment")
    public ResponseEntity<CashPaymentResponse> acceptCash(@PathVariable String registrationId,
                                                          @Valid @RequestBody(required = false) CashPaymentRequest request,
                                                          Authentication authentication, HttpServletRequest http) {
        return ResponseEntity.ok(cashPaymentService.acceptCashByAdmin(registrationId,
                request != null ? request : new CashPaymentRequest(), authentication.getName(), http.getRemoteAddr()));
    }

    // Undo a cash entry made by mistake (cafe or admin cash). Body: { "reason": "Entered for the wrong student" }
    @PostMapping("/payments/{paymentId}/cancel")
    public ResponseEntity<CashPaymentResponse> cancelCash(@PathVariable String paymentId,
                                                          @Valid @RequestBody PaymentCancelRequest request,
                                                          Authentication authentication) {
        return ResponseEntity.ok(cashPaymentService.cancelCash(paymentId, request.getReason(), authentication.getName()));
    }

    // Payment list, e.g. /api/admin/payments?method=CASH&collectorType=CYBER_CAFE&settled=false
    // Filters (all optional): method UPI|CASH, status, collectedBy (user id), cyberCafeId,
    // collectorType SUPER_ADMIN|CYBER_CAFE, settled true|false, fromDate, toDate (payment date)
    @GetMapping("/payments")
    public ResponseEntity<List<PaymentRepository.AdminPaymentRow>> list(
            @RequestParam(required = false) String method,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String collectedBy,
            @RequestParam(required = false) String cyberCafeId,
            @RequestParam(required = false) String collectorType,
            @RequestParam(required = false) Boolean settled,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ResponseEntity.ok(cashPaymentService.list(method, status, collectedBy, cyberCafeId, collectorType,
                settled, fromDate, toDate));
    }

    // Allow / stop a cyber cafe taking cash. Body: { "allowed": true, "cashLimit": 10000 } or { "allowed": false }
    @PutMapping("/cyber-cafes/{cyberCafeId}/cash-permission")
    public ResponseEntity<MessageResponse> cashPermission(@PathVariable String cyberCafeId,
                                                          @Valid @RequestBody CafeCashPermissionRequest request,
                                                          Authentication authentication) {
        cashPaymentService.setCafeCashPermission(cyberCafeId, request.getAllowed(), request.getCashLimit(),
                authentication.getName());
        return ResponseEntity.ok(new MessageResponse(Boolean.TRUE.equals(request.getAllowed())
                ? "Cash payments allowed for this cyber cafe" : "Cash payments stopped for this cyber cafe"));
    }

    // The cafe handed over its cash. Body: { "paymentIds": ["..."], "reference": "UPI 4521..." }
    // (paymentIds left out = every unsettled cash payment of the cafe)
    @PostMapping("/cyber-cafes/{cyberCafeId}/settle")
    public ResponseEntity<CafeSettleResponse> settle(@PathVariable String cyberCafeId,
                                                     @Valid @RequestBody CafeSettleRequest request,
                                                     Authentication authentication) {
        return ResponseEntity.ok(cashPaymentService.settleCafeCash(cyberCafeId, request.getPaymentIds(),
                request.getReference(), authentication.getName()));
    }
}