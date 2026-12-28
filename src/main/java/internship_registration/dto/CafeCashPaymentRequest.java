package internship_registration.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * POST /api/cyber-cafe/registrations/{registrationId}/cash-payment (approved cyber cafe only).
 * Amount, date and receipt number are set by the server; the cafe can only add a note.
 */
@Data
public class CafeCashPaymentRequest {

    @Size(max = 500, message = "Note can be at most 500 characters")
    private String note;
}