package internship_registration.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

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

    // Optional. Empty = no limit. Counts every registration of the batch except CANCELLED ones.
    @Min(value = 1, message = "Maximum students must be at least 1")
    private Integer maxStudents;

    // Optional registration window, India time, e.g. "2026-12-10T09:00" (the frontend's datetime-local value).
    // Empty start = open immediately; empty end = open until the admin closes the batch.
    private LocalDateTime registrationStartDate;
    private LocalDateTime registrationEndDate;
}