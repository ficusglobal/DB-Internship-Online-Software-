package internship_registration.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Body of PUT /api/admin/cyber-cafes/{id}/verify and /unverify (the body is optional).
 * note: for /unverify, the reason shown to the cafe (e.g. "Shop address could not be confirmed");
 *       for /verify, an optional remark.
 */
@Data
public class CyberCafeVerificationRequest {

    @Size(max = 500, message = "Note can be at most 500 characters")
    private String note;
}