package internship_registration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * POST /api/admin/cyber-cafes/{cyberCafeId}/settle (super admin only): the cafe handed over its cash.
 * paymentIds empty or left out = every unsettled cash payment of that cafe.
 */
@Data
public class CafeSettleRequest {

    private List<String> paymentIds;

    @NotBlank(message = "Please give a reference, e.g. the UPI transaction id or 'Cash received at office'")
    @Size(max = 255, message = "Reference can be at most 255 characters")
    private String reference;
}