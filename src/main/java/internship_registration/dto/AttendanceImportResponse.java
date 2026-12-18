package internship_registration.dto;

public record AttendanceImportResponse(
        int presentCount,
        int absentCount,
        int keptManualCount,
        int lockedApprovedCount) {
}