package internship_registration.controller;

import internship_registration.service.MailHealthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Super admin only (SecurityConfig: /api/admin/**). Finds out why emails do not arrive.
 *   GET  /api/admin/mail/status                    logs in to the mail server, sends nothing
 *   POST /api/admin/mail/test?to=you@example.com   sends a test email now and returns the exact error + fix
 */
@RestController
@RequestMapping("/api/admin/mail")
@RequiredArgsConstructor
public class MailTestController {

    private final MailHealthService mailHealthService;

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(mailHealthService.status());
    }

    @PostMapping("/test")
    public ResponseEntity<Map<String, Object>> test(@RequestParam String to) {
        return ResponseEntity.ok(mailHealthService.sendTest(to));
    }
}