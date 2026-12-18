package internship_registration.dto;

import java.util.List;

public record AttendanceApprovalResponse(
        List<String> done,
        List<Skipped> skipped) {

    public record Skipped(String registrationId, String reason) {
    }
}