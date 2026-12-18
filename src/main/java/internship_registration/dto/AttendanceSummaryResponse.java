package internship_registration.dto;

import java.util.List;

public record AttendanceSummaryResponse(
        long classDates,
        List<AttendanceSummaryRow> students) {
}