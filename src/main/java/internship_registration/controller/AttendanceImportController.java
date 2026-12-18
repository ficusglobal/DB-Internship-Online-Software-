package internship_registration.controller;

import internship_registration.dto.AttendanceImportResponse;
import internship_registration.service.AttendanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

/** Attendance list upload (admin and super admin). */
@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class AttendanceImportController {

    private final AttendanceService attendanceService;

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AttendanceImportResponse> importList(
            @RequestParam("file") MultipartFile file,
            @RequestParam Integer batchId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            Authentication authentication) {
        return ResponseEntity.ok(attendanceService.importList(batchId, date, file, authentication.getName()));
    }
}