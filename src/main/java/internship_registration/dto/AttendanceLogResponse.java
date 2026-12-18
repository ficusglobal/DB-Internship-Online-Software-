package internship_registration.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public record AttendanceLogResponse(
        String registrationId,
        String studentName,
        String programme,
        String department,
        String collegeName,
        String collegeRollNumber,
        String universityRegistrationNumber,
        String courseName,
        String courseCode,
        String batchName,
        LocalDate batchStartDate,
        LocalDate batchEndDate,
        String supervisorName,
        boolean approved,
        LocalDateTime approvedAt,
        List<Entry> entries) {

    public record Entry(
            LocalDate date,
            @JsonFormat(pattern = "HH:mm") LocalTime timeIn,
            @JsonFormat(pattern = "HH:mm") LocalTime timeOut,
            Integer totalMinutes,
            String remark) {
    }
}