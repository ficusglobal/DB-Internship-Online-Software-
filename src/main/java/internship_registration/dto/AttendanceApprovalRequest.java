package internship_registration.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record AttendanceApprovalRequest(
        @NotEmpty(message = "Select at least one student")
        @Size(max = 1000, message = "At most 1000 students at a time")
        List<String> registrationIds) {
}