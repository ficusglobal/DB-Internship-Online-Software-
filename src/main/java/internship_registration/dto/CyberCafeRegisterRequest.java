package internship_registration.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * POST /api/auth/register/cybercafe
 * The email must be verified first, exactly like a student's:
 *   1. POST /api/auth/register/email/send-otp     { "email" }
 *   2. POST /api/auth/register/email/verify-otp   { "email", "otp" }  -> emailVerificationToken
 *   3. POST /api/auth/register/cybercafe          (this request, with that token)
 * The new cafe then waits for a super admin to approve it before it can register students.
 */
@Data
public class CyberCafeRegisterRequest {

    @NotBlank(message = "Owner name is required")
    @Size(max = 150, message = "Owner name can be at most 150 characters")
    private String ownerName;

    @NotBlank(message = "Shop name is required")
    @Size(max = 255, message = "Shop name can be at most 255 characters")
    private String shopName;

    @NotBlank(message = "Email is required")
    @Size(max = 255, message = "Email can be at most 255 characters")
    @Email(regexp = "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$", message = "Please provide a valid email, e.g. name@example.com")
    private String email;

    // From POST /api/auth/register/email/verify-otp (valid 30 minutes, usable once)
    @NotBlank(message = "Please verify your email with the OTP before registering")
    private String emailVerificationToken;

    @NotBlank(message = "Mobile number is required")
    @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Enter a valid 10-digit mobile number starting with 6, 7, 8 or 9")
    private String mobileNo;

    @NotBlank(message = "Password is required")
    private String password;

    @NotBlank(message = "Confirm password is required")
    private String confirmPassword;

    @Size(max = 1000, message = "Address can be at most 1000 characters")
    private String address;
}