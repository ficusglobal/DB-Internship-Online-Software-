package internship_registration.service;

import internship_registration.dto.CafeCashOverviewResponse;
import internship_registration.dto.CafeSettleResponse;
import internship_registration.dto.CashPaymentRequest;
import internship_registration.dto.CashPaymentResponse;
import internship_registration.entity.CyberCafe;
import internship_registration.entity.InternshipRegistration;
import internship_registration.entity.Payment;
import internship_registration.entity.enums.ConsentStatus;
import internship_registration.entity.enums.PaymentMethod;
import internship_registration.entity.enums.RegistrationStatus;
import internship_registration.exception.DuplicateResourceException;
import internship_registration.exception.ResourceInUseException;
import internship_registration.repository.CyberCafeRepository;
import internship_registration.repository.InternshipRegistrationRepository;
import internship_registration.repository.PaymentRepository;
import internship_registration.repository.StudentAcceptanceLetterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

/**
 * Cash (offline) payments. Two kinds of collector:
 *  - super admin: may enter a receipt number and an earlier payment date; the cash is settled at once
 *  - cyber cafe with cash permission: only for students it registered itself, amount/date/receipt set by the server,
 *    cash stays "not settled" until a super admin confirms the cafe handed it over, and it can hold at most its limit
 * Either way the payment does what a confirmed online payment does: the registration becomes ENROLLED and the
 * normal enrollment email (with the WhatsApp link) goes out.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CashPaymentService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final String PAID = "PAID";

    private final InternshipRegistrationRepository registrationRepository;
    private final PaymentRepository paymentRepository;
    private final StudentAcceptanceLetterRepository letterRepository;
    private final CyberCafeRepository cyberCafeRepository;
    private final EnrollmentNotificationService enrollmentNotificationService;

    // ------------------------------------------------------------------ super admin takes cash

    @Transactional
    public CashPaymentResponse acceptCashByAdmin(String registrationId, CashPaymentRequest request,
                                                 String adminUserId, String ip) {
        InternshipRegistration reg = lockPayableRegistration(registrationId);

        LocalDate today = LocalDate.now();
        LocalDate paidDate = request.getPaidDate() != null ? request.getPaidDate() : today;
        if (paidDate.isAfter(today)) {
            throw new IllegalArgumentException("Payment date cannot be in the future");
        }
        LocalDateTime registeredAt = registrationTime(reg);
        if (registeredAt != null && paidDate.isBefore(registeredAt.toLocalDate())) {
            throw new IllegalArgumentException("Payment date cannot be before the registration date ("
                    + registeredAt.toLocalDate() + ")");
        }

        String receipt = request.getReceiptNumber() != null ? request.getReceiptNumber().trim() : "";
        if (receipt.isEmpty()) {
            receipt = newReceipt("CASH", paidDate);
        } else if (paymentRepository.existsByReceiptNumber(receipt)) {
            throw new DuplicateResourceException("Receipt number " + receipt + " is already used");
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime paidAt = paidDate.equals(today) ? now : paidDate.atTime(LocalTime.NOON);
        Payment payment = recordCash(reg, adminUserId, paidAt, receipt, request.getNote(), ip);
        // The money is already with the portal team
        payment.setSettledAt(now);
        payment.setSettledBy(adminUserId);
        payment.setSettlementReference("Collected by super admin");
        paymentRepository.save(payment);

        log.info("Super admin {} accepted cash {} for registration {} (receipt {})",
                adminUserId, payment.getAmount(), reg.getId(), receipt);
        return toResponse(payment, reg);
    }

    // ------------------------------------------------------------------ cyber cafe takes cash

    @Transactional
    public CashPaymentResponse acceptCashByCafe(String registrationId, String note, String cafeUserId, String ip) {
        CyberCafe cafe = cyberCafeRepository.findByUserId(cafeUserId)
                .orElseThrow(() -> new AccessDeniedException("Only cyber cafes can use this"));
        // Locked so two cash entries of the same cafe can't pass the limit together
        cafe = cyberCafeRepository.findByIdForUpdate(cafe.getId()).orElseThrow();
        if (!Boolean.TRUE.equals(cafe.getIsVerified())) {
            throw new AccessDeniedException("Your cyber cafe is not approved. Please contact the portal team.");
        }
        if (!Boolean.TRUE.equals(cafe.getCashAllowed()) || cafe.getCashLimit() == null) {
            throw new AccessDeniedException("Your cyber cafe is not allowed to accept cash payments. "
                    + "The student can pay online.");
        }

        // Ownership first, so a cafe learns nothing about other students
        InternshipRegistration reg = lockRegistration(registrationId);
        if (reg.getCyberCafe() == null || !cafe.getId().equals(reg.getCyberCafe().getId())) {
            throw new AccessDeniedException("You can accept cash only for students registered by your cyber cafe");
        }
        assertPayable(reg);

        BigDecimal held = paymentRepository.sumUnsettledCash(cafeUserId);
        if (held.add(reg.getPayableAmount()).compareTo(cafe.getCashLimit()) > 0) {
            throw new IllegalArgumentException("Cash limit reached: your cafe holds Rs " + held.toPlainString()
                    + " not yet handed over (limit Rs " + cafe.getCashLimit().toPlainString()
                    + "). Please settle with the portal team before accepting more cash.");
        }

        LocalDateTime now = LocalDateTime.now();
        Payment payment = recordCash(reg, cafeUserId, now, newReceipt("CC", now.toLocalDate()), note, ip);
        log.info("Cyber cafe {} accepted cash {} for registration {} (receipt {}, not settled)",
                cafe.getId(), payment.getAmount(), reg.getId(), payment.getReceiptNumber());
        return toResponse(payment, reg);
    }

    /** The cafe's cash permission, what it still holds, and its cash payments (newest first). */
    @Transactional(readOnly = true)
    public CafeCashOverviewResponse cafeOverview(String cafeUserId) {
        CyberCafe cafe = cyberCafeRepository.findByUserId(cafeUserId)
                .orElseThrow(() -> new AccessDeniedException("Only cyber cafes can use this"));
        BigDecimal held = paymentRepository.sumUnsettledCash(cafeUserId);
        BigDecimal limit = Boolean.TRUE.equals(cafe.getCashAllowed()) ? cafe.getCashLimit() : null;
        BigDecimal remaining = limit == null ? BigDecimal.ZERO : limit.subtract(held).max(BigDecimal.ZERO);
        return CafeCashOverviewResponse.builder()
                .cashAllowed(Boolean.TRUE.equals(cafe.getCashAllowed()))
                .cashLimit(limit)
                .unsettledCash(held)
                .remainingLimit(remaining)
                .payments(paymentRepository.findForAdmin(PaymentMethod.CASH.name(), null, cafeUserId,
                        null, null, null, null, null))
                .build();
    }

    // ------------------------------------------------------------------ super admin manages cafes' cash

    /** Turn a cafe's cash permission on (with a limit) or off. Off takes effect at once. */
    @Transactional
    public void setCafeCashPermission(String cyberCafeId, boolean allowed, BigDecimal cashLimit, String adminUserId) {
        CyberCafe cafe = cyberCafeRepository.findById(cyberCafeId)
                .orElseThrow(() -> new NoSuchElementException("Cyber cafe not found: " + cyberCafeId));
        if (allowed) {
            if (!Boolean.TRUE.equals(cafe.getIsVerified())) {
                throw new IllegalArgumentException("Approve the cyber cafe first, then allow cash");
            }
            if (cashLimit == null) {
                throw new IllegalArgumentException("Please set a cash limit");
            }
            cafe.setCashLimit(cashLimit);
        }
        cafe.setCashAllowed(allowed);
        cafe.setCashAllowedAt(LocalDateTime.now());
        cafe.setCashAllowedBy(adminUserId);
        cafe.setUpdatedBy(adminUserId);
        cyberCafeRepository.save(cafe);
        log.info("Super admin {} set cash permission of cyber cafe {} to {} (limit {})",
                adminUserId, cyberCafeId, allowed, cafe.getCashLimit());
    }

    /** The cafe handed over its cash: mark those payments (or all its unsettled cash) as settled. */
    @Transactional
    public CafeSettleResponse settleCafeCash(String cyberCafeId, List<String> paymentIds, String reference,
                                             String adminUserId) {
        CyberCafe cafe = cyberCafeRepository.findByIdForUpdate(cyberCafeId)
                .orElseThrow(() -> new NoSuchElementException("Cyber cafe not found: " + cyberCafeId));
        String cafeUserId = cafe.getUser().getId();

        List<Payment> toSettle;
        if (paymentIds == null || paymentIds.isEmpty()) {
            toSettle = paymentRepository.findByCollectedByAndPaymentMethodAndStatusAndSettledAtIsNull(
                    cafeUserId, PaymentMethod.CASH, PAID);
        } else {
            toSettle = new ArrayList<>();
            for (String id : paymentIds) {
                Payment p = paymentRepository.findById(id)
                        .orElseThrow(() -> new NoSuchElementException("Payment not found: " + id));
                if (!cafeUserId.equals(p.getCollectedBy()) || p.getPaymentMethod() != PaymentMethod.CASH
                        || !PAID.equalsIgnoreCase(p.getStatus()) || p.getSettledAt() != null) {
                    throw new IllegalArgumentException("Payment " + id
                            + " is not an unsettled cash payment of this cyber cafe");
                }
                toSettle.add(p);
            }
        }
        if (toSettle.isEmpty()) {
            throw new IllegalArgumentException("This cyber cafe has no unsettled cash");
        }

        LocalDateTime now = LocalDateTime.now();
        BigDecimal total = BigDecimal.ZERO;
        List<String> ids = new ArrayList<>();
        for (Payment p : toSettle) {
            p.setSettledAt(now);
            p.setSettledBy(adminUserId);
            p.setSettlementReference(reference.trim());
            p.setUpdatedBy(adminUserId);
            paymentRepository.save(p);
            total = total.add(p.getAmount());
            ids.add(p.getId());
        }
        log.info("Super admin {} settled {} cash payment(s) of cyber cafe {}: Rs {} ({})",
                adminUserId, ids.size(), cyberCafeId, total, reference.trim());
        return CafeSettleResponse.builder()
                .cyberCafeId(cyberCafeId)
                .settledPaymentIds(ids)
                .settledAmount(total)
                .unsettledCash(paymentRepository.sumUnsettledCash(cafeUserId))
                .build();
    }

    /** Undo a cash entry made by mistake (super admin only), while no acceptance letter has been issued. */
    @Transactional
    public CashPaymentResponse cancelCash(String paymentId, String reason, String adminUserId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new NoSuchElementException("Payment not found: " + paymentId));
        if (payment.getPaymentMethod() != PaymentMethod.CASH) {
            throw new IllegalArgumentException("Only cash payments can be cancelled here; refund UPI payments in Razorpay");
        }
        if (!PAID.equalsIgnoreCase(payment.getStatus())) {
            throw new IllegalArgumentException("This payment is not active (status: " + payment.getStatus() + ")");
        }
        InternshipRegistration reg = registrationRepository.findByIdForUpdate(payment.getRegistrationId())
                .orElseThrow(() -> new NoSuchElementException("Registration not found: " + payment.getRegistrationId()));
        if (letterRepository.findByRegistrationId(reg.getId()).isPresent()) {
            throw new ResourceInUseException("An acceptance letter has already been issued for this student, "
                    + "so the payment can't be cancelled");
        }
        if (reg.getStatus() != RegistrationStatus.ENROLLED) {
            throw new ResourceInUseException("The internship has already started for this student (status: "
                    + reg.getStatus() + "), so the payment can't be cancelled");
        }

        payment.setStatus("CANCELLED");
        payment.setNotes(appendNote(payment.getNotes(), "Cancelled by super admin: " + reason.trim()));
        payment.setUpdatedBy(adminUserId);
        paymentRepository.save(payment);

        // Back to unpaid, unless another payment (e.g. a late UPI one) still covers it
        if (paymentRepository.findByRegistrationIdAndStatus(reg.getId(), PAID).isEmpty()) {
            reg.setStatus(RegistrationStatus.PAYMENT_PENDING);
            reg.setUpdatedBy(adminUserId);
            registrationRepository.save(reg);
        }
        log.info("Super admin {} cancelled cash payment {} for registration {} (was settled: {}): {}",
                adminUserId, paymentId, reg.getId(), payment.getSettledAt() != null, reason.trim());
        return toResponse(payment, reg);
    }

    /** Payment list (super admin): every filter is optional; dates are the payment date, both days included. */
    @Transactional(readOnly = true)
    public List<PaymentRepository.AdminPaymentRow> list(String method, String status, String collectedBy,
                                                        String cyberCafeId, String collectorType, Boolean settled,
                                                        LocalDate fromDate, LocalDate toDate) {
        if (fromDate != null && toDate != null && toDate.isBefore(fromDate)) {
            throw new IllegalArgumentException("toDate cannot be before fromDate");
        }
        String m = blankToNull(method);
        if (m != null) {
            m = m.toUpperCase(Locale.ROOT);
            if ("ONLINE".equals(m)) {
                m = PaymentMethod.UPI.name();   // every online payment counts as UPI
            }
            try {
                m = PaymentMethod.valueOf(m).name();
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("method must be UPI or CASH");
            }
        }
        String type = blankToNull(collectorType);
        if (type != null) {
            type = type.toUpperCase(Locale.ROOT);
            if (!type.equals("SUPER_ADMIN") && !type.equals("CYBER_CAFE")) {
                throw new IllegalArgumentException("collectorType must be SUPER_ADMIN or CYBER_CAFE");
            }
        }
        String st = blankToNull(status);
        return paymentRepository.findForAdmin(m, st == null ? null : st.toUpperCase(Locale.ROOT),
                blankToNull(collectedBy), blankToNull(cyberCafeId), type,
                settled == null ? null : settled.toString(),
                fromDate == null ? null : fromDate.atStartOfDay(),
                toDate == null ? null : toDate.plusDays(1).atStartOfDay());
    }

    // ------------------------------------------------------------------ shared steps

    private InternshipRegistration lockPayableRegistration(String registrationId) {
        InternshipRegistration reg = lockRegistration(registrationId);
        assertPayable(reg);
        return reg;
    }

    // Locked until saved, so a double click can't record cash twice
    private InternshipRegistration lockRegistration(String registrationId) {
        return registrationRepository.findByIdForUpdate(registrationId)
                .orElseThrow(() -> new NoSuchElementException("Registration not found: " + registrationId));
    }

    // Must be unpaid, with a consent letter uploaded and not rejected
    private void assertPayable(InternshipRegistration reg) {
        RegistrationStatus status = reg.getStatus();
        if (status != RegistrationStatus.REGISTERED && status != RegistrationStatus.PAYMENT_PENDING) {
            throw new IllegalArgumentException(status == RegistrationStatus.CANCELLED
                    ? "This registration is cancelled"
                    : "This student has already paid (status: " + status + ")");
        }
        // Same rule as UPI payment: consent letter uploaded and not rejected
        if (reg.getConsentLetterUrl() == null || reg.getConsentLetterUrl().isBlank()) {
            throw new IllegalArgumentException("Please upload the consent letter before accepting the payment");
        }
        if (reg.getConsentStatus() == ConsentStatus.REJECTED) {
            throw new IllegalArgumentException(
                    "The consent letter was rejected. Please upload a new one before accepting the payment");
        }
        // Money already recorded (e.g. status changed by hand while a payment exists): never take cash twice
        List<Payment> paid = paymentRepository.findByRegistrationIdAndStatus(reg.getId(), PAID);
        if (!paid.isEmpty()) {
            throw new IllegalArgumentException("This student already has a paid payment (receipt "
                    + paid.get(0).getReceiptNumber() + "). Please check before accepting cash.");
        }
    }

    // Cancels unfinished UPI attempts, saves the cash payment (amount = payable amount), enrolls the student and
    // sends the normal enrollment email after commit
    private Payment recordCash(InternshipRegistration reg, String collectorUserId, LocalDateTime paidAt,
                               String receipt, String note, String ip) {
        for (Payment open : paymentRepository.findByRegistrationIdAndStatus(reg.getId(), "CREATED")) {
            open.setStatus("CANCELLED");
            open.setNotes(appendNote(open.getNotes(), "Cancelled: paid in cash"));
            paymentRepository.save(open);
        }
        Payment payment = Payment.builder()
                .registrationId(reg.getId())
                .amount(reg.getPayableAmount())
                .currency("INR")
                .status(PAID)
                .paymentMethod(PaymentMethod.CASH)
                .receiptNumber(receipt)
                .collectedBy(collectorUserId)
                .collectedIp(ip)
                .paidAt(paidAt)
                .notes(note == null || note.isBlank() ? null : note.trim())
                .build();
        payment.setCreatedBy(collectorUserId);
        payment = paymentRepository.save(payment);

        reg.setStatus(RegistrationStatus.ENROLLED);
        reg.setUpdatedBy(collectorUserId);
        registrationRepository.save(reg);
        sendEnrollmentMailAfterCommit(reg.getId());
        return payment;
    }

    private static LocalDateTime registrationTime(InternshipRegistration reg) {
        return reg.getRegisteredAt() != null ? reg.getRegisteredAt() : reg.getCreatedAt();
    }

    private CashPaymentResponse toResponse(Payment payment, InternshipRegistration reg) {
        return CashPaymentResponse.builder()
                .paymentId(payment.getId())
                .registrationId(reg.getId())
                .amount(payment.getAmount())
                .paymentMethod(payment.getPaymentMethod().name())
                .paymentStatus(payment.getStatus())
                .receiptNumber(payment.getReceiptNumber())
                .paidAt(payment.getPaidAt())
                .collectedBy(payment.getCollectedBy())
                .settled(payment.getSettledAt() != null)
                .registrationStatus(reg.getStatus().name())
                .build();
    }

    private String newReceipt(String prefix, LocalDate date) {
        String receipt;
        do {
            byte[] random = new byte[4];
            RANDOM.nextBytes(random);
            receipt = prefix + "-" + date.format(DateTimeFormatter.BASIC_ISO_DATE) + "-" + HEX.formatHex(random);
        } while (paymentRepository.existsByReceiptNumber(receipt));
        return receipt;
    }

    private static String appendNote(String existing, String line) {
        return existing == null || existing.isBlank() ? line : existing + "\n" + line;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    // Same as UPI payments: the email goes out only after the payment is saved, and a mail problem never undoes it
    private void sendEnrollmentMailAfterCommit(String registrationId) {
        Runnable task = () -> {
            try {
                enrollmentNotificationService.notifyEnrolled(registrationId);
            } catch (Exception e) {
                log.error("Could not send the enrollment email for registration {}: {}", registrationId, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}