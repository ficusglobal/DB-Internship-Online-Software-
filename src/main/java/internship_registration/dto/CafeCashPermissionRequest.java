package internship_registration.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * PUT /api/admin/cyber-cafes/{cyberCafeId}/cash-permission (super admin only).
 * { "allowed": true, "cashLimit": 10000 }  or  { "allowed": false }
 */
@Data
public class CafeCashPermissionRequest {

    @NotNull(message = "allowed is required (true or false)")
    private Boolean allowed;

    // Required when allowed = true: most cash (rupees) the cafe may hold before settling
    @DecimalMin(value = "1", message = "Cash limit must be at least 1")
    @Digits(integer = 8, fraction = 2, message = "Cash limit is too large")
    private BigDecimal cashLimit;
}