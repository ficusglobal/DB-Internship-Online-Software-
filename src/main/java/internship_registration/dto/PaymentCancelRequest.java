package internship_registration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** POST /api/admin/payments/{paymentId}/cancel (super admin only): undo a cash entry made by mistake. */
@Data
public class PaymentCancelRequest {

    @NotBlank(message = "Please give a reason for cancelling")
    @Size(max = 500, message = "Reason can be at most 500 characters")
    private String reason;
}