package internship_registration.dto;

import java.time.LocalDateTime;

public record AttendanceSummaryRow(
        String registrationId,
        String universityRegistrationNumber,
        String studentName,
        String email,
        String mobileNo,
        String collegeName,
        long presentDays,
        long absentDays,
        long totalMinutes,
        boolean approved,
        LocalDateTime approvedAt) {
}