package internship_registration.dto;

import java.time.LocalDateTime;

public record StudentAttendanceLogItem(
        String registrationId,
        String courseName,
        String batchName,
        boolean canDownload,
        LocalDateTime approvedAt) {
}