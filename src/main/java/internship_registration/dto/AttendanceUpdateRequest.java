package internship_registration.dto;

import internship_registration.entity.enums.AttendanceStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.LocalTime;

public record AttendanceUpdateRequest(
        AttendanceStatus status,
        LocalTime timeIn,
        LocalTime timeOut,
        @Min(value = 0, message = "totalMinutes cannot be negative")
        @Max(value = 1440, message = "totalMinutes cannot be more than 1440 (24 hours)")
        Integer totalMinutes,
        @Size(max = 500, message = "remark can be at most 500 characters")
        String remark) {
}