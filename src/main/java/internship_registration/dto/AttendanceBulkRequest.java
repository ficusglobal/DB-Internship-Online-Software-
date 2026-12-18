package internship_registration.dto;

import internship_registration.entity.enums.AttendanceStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record AttendanceBulkRequest(
        @NotNull(message = "batchId is required")
        Integer batchId,
        @NotNull(message = "date is required")
        LocalDate date,
        @NotEmpty(message = "Add at least one student")
        @Size(max = 2000, message = "At most 2000 students at a time")
        List<@Valid Entry> entries) {

    public record Entry(
            @NotBlank(message = "registrationId is required")
            String registrationId,
            @NotNull(message = "status is required (PRESENT or ABSENT)")
            AttendanceStatus status,
            LocalTime timeIn,
            LocalTime timeOut,
            @Min(value = 0, message = "totalMinutes cannot be negative")
            @Max(value = 1440, message = "totalMinutes cannot be more than 1440 (24 hours)")
            Integer totalMinutes,
            @Size(max = 500, message = "remark can be at most 500 characters")
            String remark) {
    }
}