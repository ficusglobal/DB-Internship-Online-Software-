package internship_registration.entity;

import jakarta.persistence.*;
import lombok.*;

import internship_registration.entity.enums.PaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Payment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", length = 36)
    private String id;

    @Column(name = "registration_id", nullable = false)
    private String registrationId;

    // Empty for cash payments (no Razorpay order)
    @Column(name = "razorpay_order_id", unique = true)
    private String razorpayOrderId;

    @Column(name = "razorpay_payment_id", unique = true)
    private String razorpayPaymentId;

    @Column(name = "razorpay_signature")
    private String razorpaySignature;

    @Column(name = "amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 10)
    private String currency;

    @Column(name = "status", nullable = false, length = 50)
    private String status; // CREATED, PAID, FAILED, CANCELLED

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false)
    private PaymentMethod paymentMethod;

    // Super admin who took the cash (users.id); empty for online payments
    @Column(name = "collected_by")
    private String collectedBy;

    // When the money was received (online: when confirmed; cash: the date entered / the moment of entry)
    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    // Cash held by a cyber cafe is "not settled" until a super admin confirms the cafe handed it over.
    // Cash taken by a super admin is settled at once.
    @Column(name = "settled_at")
    private LocalDateTime settledAt;

    @Column(name = "settled_by")
    private String settledBy;

    @Column(name = "settlement_reference")
    private String settlementReference;

    // IP address of the device that recorded a cash payment (audit)
    @Column(name = "collected_ip", length = 64)
    private String collectedIp;

    @Column(name = "receipt_number", length = 100)
    private String receiptNumber;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;
}