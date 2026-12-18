package internship_registration.controller;

import internship_registration.dto.*;
import internship_registration.service.AttendanceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Super admin attendance APIs. */
@RestController
@RequestMapping("/api/admin/attendance")
@RequiredArgsConstructor
public class AdminAttendanceController {

    private final AttendanceService attendanceService;

    // Day sheet for one date
    @GetMapping
    public ResponseEntity<List<AttendanceStudentRow>> listForDate(
            @RequestParam Integer batchId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(attendanceService.listForDate(batchId, date));
    }

    // Mark many students for one date
    @PostMapping("/bulk")
    public ResponseEntity<AttendanceBulkResponse> bulkMark(@Valid @RequestBody AttendanceBulkRequest request,
                                                           Authentication authentication) {
        return ResponseEntity.ok(attendanceService.bulkMark(request, authentication.getName()));
    }

    // Edit one student on one date
    @PutMapping("/{registrationId}")
    public ResponseEntity<AttendanceStudentRow> update(
            @PathVariable String registrationId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @Valid @RequestBody AttendanceUpdateRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(attendanceService.update(registrationId, date, request, authentication.getName()));
    }

    // Totals per student for the whole batch
    @GetMapping("/summary")
    public ResponseEntity<AttendanceSummaryResponse> summary(@RequestParam Integer batchId) {
        return ResponseEntity.ok(attendanceService.summary(batchId));
    }

    // Every class date of one student
    @GetMapping("/students/{registrationId}")
    public ResponseEntity<StudentAttendanceDetailResponse> studentDetail(@PathVariable String registrationId) {
        return ResponseEntity.ok(attendanceService.studentDetail(registrationId));
    }

    @PostMapping("/approve")
    public ResponseEntity<AttendanceApprovalResponse> approve(
            @Valid @RequestBody AttendanceApprovalRequest request, Authentication authentication) {
        return ResponseEntity.ok(attendanceService.approve(request.registrationIds(), authentication.getName()));
    }

    @PostMapping("/unapprove")
    public ResponseEntity<AttendanceApprovalResponse> unapprove(@Valid @RequestBody AttendanceApprovalRequest request) {
        return ResponseEntity.ok(attendanceService.unapprove(request.registrationIds()));
    }

    // Log preview (Annexure VII)
    @GetMapping("/log/{registrationId}")
    public ResponseEntity<AttendanceLogResponse> log(@PathVariable String registrationId) {
        return ResponseEntity.ok(attendanceService.logForAdmin(registrationId));
    }
}