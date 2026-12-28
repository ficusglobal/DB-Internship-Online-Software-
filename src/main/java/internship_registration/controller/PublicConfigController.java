package internship_registration.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Public settings the frontend needs before showing forms, e.g. whether the email OTP step is shown. */
@RestController
@RequestMapping("/api/public/config")
public class PublicConfigController {

    @Value("${app.registration.email-otp-required:true}")
    private boolean emailOtpRequired;

    // { "emailVerificationRequired": false } -> hide the OTP step in student registration
    @GetMapping
    public ResponseEntity<Map<String, Boolean>> config() {
        return ResponseEntity.ok(Map.of("emailVerificationRequired", emailOtpRequired));
    }
}