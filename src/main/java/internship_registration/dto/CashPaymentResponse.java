package internship_registration.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Result of accepting or cancelling a cash payment. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CashPaymentResponse {
    private String paymentId;
    private String registrationId;
    private BigDecimal amount;
    private String paymentMethod;
    private String paymentStatus;
    private String receiptNumber;
    private LocalDateTime paidAt;
    private String collectedBy;
    private Boolean settled;            // false = a cyber cafe still holds this cash
    private String registrationStatus;
}