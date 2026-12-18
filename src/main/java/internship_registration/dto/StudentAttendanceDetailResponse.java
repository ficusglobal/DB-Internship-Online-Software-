package internship_registration.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public record StudentAttendanceDetailResponse(
        String registrationId,
        boolean approved,
        LocalDateTime approvedAt,
        String approvedByName,
        boolean canApprove,
        String approveBlockedReason,
        List<Day> days) {

    public record Day(
            LocalDate date,
            String status,
            @JsonFormat(pattern = "HH:mm") LocalTime timeIn,
            @JsonFormat(pattern = "HH:mm") LocalTime timeOut,
            Integer totalMinutes,
            String source,
            String remark,
            String markedByName,
            LocalDateTime markedAt) {
    }
}