package internship_registration.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalTime;

public record AttendanceStudentRow(
        String registrationId,
        String universityRegistrationNumber,
        String studentName,
        String email,
        String mobileNo,
        String collegeName,
        String collegeRollNumber,
        String status,
        @JsonFormat(pattern = "HH:mm") LocalTime timeIn,
        @JsonFormat(pattern = "HH:mm") LocalTime timeOut,
        Integer totalMinutes,
        String source,
        String remark,
        boolean approved) {
}