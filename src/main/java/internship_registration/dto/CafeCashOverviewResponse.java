package internship_registration.dto;

import internship_registration.repository.PaymentRepository;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/** GET /api/cyber-cafe/payments: the cafe's cash permission, what it holds, and its cash payments. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CafeCashOverviewResponse {
    private Boolean cashAllowed;
    private BigDecimal cashLimit;
    private BigDecimal unsettledCash;      // cash taken and not yet handed over
    private BigDecimal remainingLimit;     // cashLimit - unsettledCash (never below 0)
    private List<PaymentRepository.AdminPaymentRow> payments;
}