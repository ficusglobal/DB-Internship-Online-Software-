package internship_registration.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Partial update: a field left out (null) keeps its current value. */
@Data
public class BatchUpdateRequest {
    private Integer courseId;
    private String batchName;
    private LocalDate startDate;
    private LocalDate endDate;
    private BigDecimal fee;
    private Integer maxStudents;
    // OPEN = takes registrations; any other value (e.g. CLOSED) stops new registrations
    private String status;
    private Boolean isActive;

    // Registration window, India time, e.g. "2026-12-10T09:00"
    private LocalDateTime registrationStartDate;
    private LocalDateTime registrationEndDate;
    // true = remove both registration dates (open again without a time window). Applied before the two dates above.
    private Boolean clearRegistrationDates;
    // true = remove the student limit
    private Boolean clearMaxStudents;
}