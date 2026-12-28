package internship_registration.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * POST /api/admin/registrations/{registrationId}/cash-payment (super admin only). All fields are optional.
 * The amount is always the registration's payable amount.
 */
@Data
public class CashPaymentRequest {

    // Number from the paper receipt book; left empty, one is created (CASH-yyyyMMdd-XXXXXXXX)
    @Size(max = 100, message = "Receipt number can be at most 100 characters")
    private String receiptNumber;

    // Day the cash was received (today or earlier); empty = today
    private LocalDate paidDate;

    @Size(max = 500, message = "Note can be at most 500 characters")
    private String note;
}