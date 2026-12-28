package internship_registration.service;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.Utils;
import internship_registration.dto.CreateOrderRequest;
import internship_registration.dto.CreateOrderResponse;
import internship_registration.dto.PaymentVerificationRequest;
import internship_registration.dto.PaymentVerificationResponse;
import internship_registration.entity.InternshipRegistration;
import internship_registration.entity.Payment;
import internship_registration.entity.User;
import internship_registration.entity.enums.ConsentStatus;
import internship_registration.entity.enums.PaymentMethod;
import internship_registration.entity.enums.RegistrationStatus;
import internship_registration.repository.InternshipRegistrationRepository;
import internship_registration.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.EnumSet;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentService {

    // Student registration email OTP switch (same setting as AuthService)
    @Value("${app.registration.email-otp-required:true}")
    private boolean emailOtpRequired;

    private final RazorpayClient razorpayClient;
    private final PaymentRepository paymentRepository;
    private final InternshipRegistrationRepository registrationRepository;
    private final EnrollmentNotificationService enrollmentNotificationService;

    @Value("${razorpay.key.id}")
    private String keyId;

    @Value("${razorpay.key.secret}")
    private String keySecret;

    @Value("${razorpay.webhook.secret:}")
    private String webhookSecret;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat RECEIPT_HEX = HexFormat.of().withUpperCase();

    // Statuses in which the fee has already been paid (or the registration is closed)
    private static final Set<RegistrationStatus> NOT_PAYABLE_STATUSES = EnumSet.of(
            RegistrationStatus.ENROLLED, RegistrationStatus.IN_PROGRESS,
            RegistrationStatus.COMPLETED, RegistrationStatus.CANCELLED);

    @Transactional
    public CreateOrderResponse createOrder(CreateOrderRequest request, String callerUserId, boolean callerIsAdmin) throws Exception {
        InternshipRegistration registration = registrationRepository.findById(request.getRegistrationId())
                .orElseThrow(() -> new IllegalArgumentException("Registration not found: " + request.getRegistrationId()));

        // Only the student who owns the registration, the cyber cafe that registered them, or an admin
        if (!callerIsAdmin && !canAccess(registration, callerUserId)) {
            throw new AccessDeniedException("You do not have access to this registration");
        }

        // While email OTP is switched on, payment opens only after the student's email has been verified
        User studentUser = registration.getStudent() != null ? registration.getStudent().getUser() : null;
        if (studentUser == null || (emailOtpRequired && !studentUser.isEmailVerified())) {
            throw new IllegalArgumentException("Please verify the student's email address before making the payment");
        }

        // Payment opens only after the consent letter has been uploaded (and was not rejected)
        if (registration.getConsentLetterUrl() == null || registration.getConsentLetterUrl().isBlank()) {
            throw new IllegalArgumentException("Please upload the consent letter before making the payment");
        }
        if (registration.getConsentStatus() == ConsentStatus.REJECTED) {
            throw new IllegalArgumentException(
                    "The consent letter was rejected. Please upload a new one before making the payment");
        }

        if (registration.getStatus() != null && NOT_PAYABLE_STATUSES.contains(registration.getStatus())) {
            throw new IllegalArgumentException("This registration is not payable (status: " + registration.getStatus() + ")");
        }

        // Amount comes from the registration (set from the batch fee), not a hardcoded number
        BigDecimal amount = registration.getPayableAmount();
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Payable amount for this registration is not valid");
        }
        String currency = "INR";
        String receiptNumber = newReceiptNumber();

        JSONObject orderRequest = new JSONObject();
        orderRequest.put("amount", amount.multiply(BigDecimal.valueOf(100)).longValue()); // paise
        orderRequest.put("currency", currency);
        orderRequest.put("receipt", receiptNumber);

        JSONObject notes = new JSONObject();
        notes.put("registrationId", registration.getId());
        orderRequest.put("notes", notes);

        Order order = razorpayClient.orders.create(orderRequest);
        String razorpayOrderId = order.get("id");

        Payment payment = Payment.builder()
                .registrationId(registration.getId())
                .razorpayOrderId(razorpayOrderId)
                .amount(amount)
                .currency(currency)
                .receiptNumber(receiptNumber)
                .status("CREATED")
                .paymentMethod(PaymentMethod.UPI)
                .build();

        paymentRepository.save(payment);

        return CreateOrderResponse.builder()
                .orderId(razorpayOrderId)
                .amount(amount)
                .currency(currency)
                .razorpayKeyId(keyId)
                .receiptNumber(receiptNumber)
                .registrationId(registration.getId())
                .build();
    }

    @Transactional
    public PaymentVerificationResponse verifyPayment(PaymentVerificationRequest request) {
        try {
            JSONObject options = new JSONObject();
            options.put("razorpay_order_id", request.getRazorpayOrderId());
            options.put("razorpay_payment_id", request.getRazorpayPaymentId());
            options.put("razorpay_signature", request.getRazorpaySignature());

            boolean isValid = Utils.verifyPaymentSignature(options, keySecret);

            if (!isValid) {
                return PaymentVerificationResponse.builder()
                        .status("FAILED")
                        .verified(false)
                        .message("Invalid payment signature")
                        .build();
            }

            Payment payment = paymentRepository.findByRazorpayOrderId(request.getRazorpayOrderId())
                    .orElseThrow(() -> new IllegalArgumentException("Payment record not found for order: " + request.getRazorpayOrderId()));

            if (!payment.getRegistrationId().equals(request.getRegistrationId())) {
                return PaymentVerificationResponse.builder()
                        .status("FAILED")
                        .verified(false)
                        .message("Payment does not belong to this registration")
                        .build();
            }

            warnIfCancelled(payment);
            payment.setRazorpayPaymentId(request.getRazorpayPaymentId());
            payment.setRazorpaySignature(request.getRazorpaySignature());
            payment.setStatus("PAID");
            payment.setPaidAt(LocalDateTime.now());
            paymentRepository.save(payment);

            updateRegistrationConfirmed(payment.getRegistrationId());

            return PaymentVerificationResponse.builder()
                    .status("SUCCESS")
                    .verified(true)
                    .message("Payment verified successfully")
                    .build();

        } catch (Exception e) {
            log.error("Payment signature verification failed", e);
            return PaymentVerificationResponse.builder()
                    .status("ERROR")
                    .verified(false)
                    .message("Verification exception: " + e.getMessage())
                    .build();
        }
    }

    /**
     * Handles asynchronous webhook events from Razorpay without needing any custom util classes.
     */
    @Transactional
    public void handleWebhookEvent(String rawPayload, String signature) {
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new IllegalStateException("Razorpay webhook secret is not configured");
        }
        try {
            // Built-in Razorpay HMAC-SHA256 signature verification
            boolean isValid = Utils.verifyWebhookSignature(rawPayload, signature, webhookSecret);
            if (!isValid) {
                log.warn("Webhook signature mismatch");
                throw new IllegalArgumentException("Invalid Razorpay webhook signature");
            }
        } catch (Exception e) {
            log.error("Failed to verify webhook signature: {}", e.getMessage());
            throw new IllegalArgumentException("Signature verification failed", e);
        }

        JSONObject event = new JSONObject(rawPayload);
        String eventType = event.getString("event");

        // Only payment events carry payload.payment.entity; any other event is acknowledged and ignored
        JSONObject payloadObj = event.optJSONObject("payload");
        JSONObject paymentObj = payloadObj == null ? null : payloadObj.optJSONObject("payment");
        JSONObject paymentEntity = paymentObj == null ? null : paymentObj.optJSONObject("entity");
        if (paymentEntity == null) {
            log.info("Ignoring webhook event {}: not a payment event", eventType);
            return;
        }

        String razorpayOrderId = paymentEntity.optString("order_id", null);
        String razorpayPaymentId = paymentEntity.optString("id", null);

        if (razorpayOrderId == null) {
            log.info("Ignoring webhook event {}: No order_id present", eventType);
            return;
        }

        Payment payment = paymentRepository.findByRazorpayOrderId(razorpayOrderId).orElse(null);
        if (payment == null) {
            log.warn("No payment found for order ID from webhook: {}", razorpayOrderId);
            return;
        }

        if ("payment.captured".equals(eventType)) {
            if (!"PAID".equalsIgnoreCase(payment.getStatus())) {
                warnIfCancelled(payment);
                payment.setStatus("PAID");
                payment.setPaidAt(LocalDateTime.now());
                payment.setRazorpayPaymentId(razorpayPaymentId);
                paymentRepository.save(payment);

                updateRegistrationConfirmed(payment.getRegistrationId());
                log.info("Webhook updated payment to PAID for order: {}", razorpayOrderId);
            }
        } else if ("payment.failed".equals(eventType)) {
            if (!"PAID".equalsIgnoreCase(payment.getStatus())) {
                payment.setStatus("FAILED");
                payment.setRazorpayPaymentId(razorpayPaymentId);
                paymentRepository.save(payment);
                log.warn("Webhook marked payment as FAILED for order: {}", razorpayOrderId);
            }
        }
    }

    // An online order is cancelled when a super admin takes cash. If Razorpay still reports money for it,
    // the student has paid twice: it is recorded as PAID and logged so the extra amount can be refunded.
    private void warnIfCancelled(Payment payment) {
        if ("CANCELLED".equalsIgnoreCase(payment.getStatus())) {
            log.warn("Online payment received for cancelled order {} (registration {}): check for a double payment "
                    + "and refund it in Razorpay", payment.getRazorpayOrderId(), payment.getRegistrationId());
        }
    }

    private void updateRegistrationConfirmed(String registrationId) {
        registrationRepository.findById(registrationId).ifPresent(reg -> {
            if (reg.getStatus() == RegistrationStatus.REGISTERED
                    || reg.getStatus() == RegistrationStatus.PAYMENT_PENDING) {
                reg.setStatus(RegistrationStatus.ENROLLED);
                registrationRepository.save(reg);
                sendEnrollmentMailAfterCommit(registrationId);
            }
        });
    }

    // The success email (with the WhatsApp group link) goes out only after the payment is safely committed,
    // and a mail problem can never undo the payment.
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


    static String newReceiptNumber() {
        byte[] random = new byte[10];
        RANDOM.nextBytes(random);
        return "RCPT-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-" + RECEIPT_HEX.formatHex(random);
    }

    private boolean canAccess(InternshipRegistration reg, String userId) {
        boolean isOwner = reg.getStudent() != null && reg.getStudent().getUser() != null
                && userId.equals(reg.getStudent().getUser().getId());
        boolean isRegisteringCafe = reg.getCyberCafe() != null && reg.getCyberCafe().getUser() != null
                && userId.equals(reg.getCyberCafe().getUser().getId());
        return isOwner || isRegisteringCafe;
    }
}