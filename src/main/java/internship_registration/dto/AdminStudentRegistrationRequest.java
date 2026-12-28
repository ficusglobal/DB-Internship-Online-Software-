package internship_registration.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/**
 * POST /api/admin/students/register (super admin only): late registration. Exactly the student registration
 * form (emailVerificationToken from the OTP included), plus an optional registration date.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AdminStudentRegistrationRequest extends StudentRegistrationRequest {

    // A day inside the batch's registration dates (not in the future); empty = the last registration day
    private LocalDate registrationDate;
}