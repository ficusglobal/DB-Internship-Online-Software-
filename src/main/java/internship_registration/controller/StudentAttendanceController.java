package internship_registration.controller;

import internship_registration.dto.AttendanceLogResponse;
import internship_registration.dto.StudentAttendanceLogItem;
import internship_registration.service.AttendanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Student's own attendance logs. */
@RestController
@RequestMapping("/api/student/attendance")
@RequiredArgsConstructor
public class StudentAttendanceController {

    private final AttendanceService attendanceService;

    @GetMapping("/logs")
    public ResponseEntity<List<StudentAttendanceLogItem>> myLogs(Authentication authentication) {
        return ResponseEntity.ok(attendanceService.myLogs(authentication.getName()));
    }

    // 409 until approved, 403 for another student's log
    @GetMapping("/logs/{registrationId}")
    public ResponseEntity<AttendanceLogResponse> myLog(@PathVariable String registrationId,
                                                       Authentication authentication) {
        return ResponseEntity.ok(attendanceService.logForStudent(registrationId, authentication.getName()));
    }
}