package internship_registration.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Data
public class BatchUpdateRequest {
    private Integer courseId;
    private String batchName;
    private LocalDate startDate;
    private LocalDate endDate;
    private BigDecimal fee;
    private Integer maxStudents;
    private String status;
    private Boolean isActive;

    private LocalDateTime registrationStartDate;
    private LocalDateTime registrationEndDate;
    private Boolean clearRegistrationDates;
    private Boolean clearMaxStudents;

    private LocalTime classStartTime;
    private LocalTime classEndTime;
    private Boolean clearClassTime;

    @Size(max = 150, message = "Supervisor name can be at most 150 characters")
    private String supervisorName;
}