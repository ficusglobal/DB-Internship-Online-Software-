package internship_registration.service;

import internship_registration.entity.InternshipBatch;
import internship_registration.entity.enums.RegistrationStatus;
import internship_registration.repository.InternshipRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * One place for the rules that decide whether a batch can take a new registration:
 *  1. the batch is active (is_active = 1)
 *  2. its status is OPEN (new batches start as OPEN; an admin closes one by setting e.g. CLOSED)
 *  3. now is on or after registration_start_date (when set)
 *  4. now is on or before registration_end_date (when set)
 *  5. fewer than max_students registrations that are not CANCELLED (when max_students is set)
 */
@Component
@RequiredArgsConstructor
public class BatchRegistrationRules {

    /** The only batch status that accepts new registrations. */
    public static final String OPEN_STATUS = "OPEN";

    private static final DateTimeFormatter SHOWN_DATE =
            DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ENGLISH);

    private final InternshipRegistrationRepository registrationRepository;

    /** Throws IllegalArgumentException (HTTP 400) with a message the student can read when the batch can't be joined. */
    public void assertOpenForRegistration(InternshipBatch batch) {
        String reason = closedReason(batch, LocalDateTime.now());
        if (reason != null) {
            throw new IllegalArgumentException(reason);
        }
    }

    /** True when a student could register for this batch right now. */
    public boolean isOpenForRegistration(InternshipBatch batch) {
        return closedReason(batch, LocalDateTime.now()) == null;
    }

    /** Seats already taken: every registration of the batch except CANCELLED ones (paid or not). */
    public long seatsTaken(Integer batchId) {
        return registrationRepository.countByBatchIdAndStatusNot(batchId, RegistrationStatus.CANCELLED);
    }

    // null = open; otherwise the reason it is closed
    private String closedReason(InternshipBatch batch, LocalDateTime now) {
        if (!Boolean.TRUE.equals(batch.getIsActive())
                || batch.getStatus() == null
                || !OPEN_STATUS.equalsIgnoreCase(batch.getStatus().trim())) {
            return "Selected batch is not open for registration";
        }
        if (batch.getRegistrationStartDate() != null && now.isBefore(batch.getRegistrationStartDate())) {
            return "Registration for this batch opens on " + SHOWN_DATE.format(batch.getRegistrationStartDate());
        }
        if (batch.getRegistrationEndDate() != null && now.isAfter(batch.getRegistrationEndDate())) {
            return "Registration for this batch closed on " + SHOWN_DATE.format(batch.getRegistrationEndDate());
        }
        if (batch.getMaxStudents() != null && seatsTaken(batch.getId()) >= batch.getMaxStudents()) {
            return "This batch is full. Please choose another batch";
        }
        return null;
    }
}