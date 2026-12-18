package internship_registration.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Data
public class BatchRequest {

    @NotNull(message = "Course ID is required")
    private Integer courseId;

    @NotNull(message = "Batch name is required")
    private String batchName;

    @NotNull(message = "Start date is required")
    @FutureOrPresent(message = "Start date cannot be in the past")
    private LocalDate startDate;

    @NotNull(message = "End date is required")
    private LocalDate endDate;

    @NotNull(message = "Fee is required")
    @DecimalMin(value = "0.01", message = "Fee must be greater than zero")
    private BigDecimal fee;

    @Min(value = 1, message = "Maximum students must be at least 1")
    private Integer maxStudents;

    private LocalDateTime registrationStartDate;
    private LocalDateTime registrationEndDate;

    private LocalTime classStartTime;
    private LocalTime classEndTime;

    @Size(max = 150, message = "Supervisor name can be at most 150 characters")
    private String supervisorName;
}