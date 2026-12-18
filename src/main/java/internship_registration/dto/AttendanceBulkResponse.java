package internship_registration.dto;

import java.util.List;

public record AttendanceBulkResponse(
        int saved,
        List<Skipped> skipped) {

    public record Skipped(String registrationId, String reason) {
    }
}