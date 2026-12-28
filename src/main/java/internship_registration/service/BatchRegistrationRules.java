package internship_registration.service;

import internship_registration.entity.InternshipBatch;
import internship_registration.entity.enums.RegistrationStatus;
import internship_registration.repository.InternshipRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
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

    /**
     * Super admin registration: the batch may be CLOSED or outside its registration dates,
     * but it must still exist as an active batch and must not be full.
     */
    public void assertOpenForAdminRegistration(InternshipBatch batch) {
        if (!Boolean.TRUE.equals(batch.getIsActive())) {
            throw new IllegalArgumentException("Selected batch is not active");
        }
        if (batch.getMaxStudents() != null && seatsTaken(batch.getId()) >= batch.getMaxStudents()) {
            throw new IllegalArgumentException("This batch is full. Please choose another batch");
        }
    }

    /**
     * Registration time for a super admin (late) registration. The date must lie inside the batch's registration
     * dates and not in the future; no date = the last day of the registration window (or now, if it hasn't ended).
     * The time of day is the current time, kept inside the window.
     */
    public static LocalDateTime registrationTimeInWindow(InternshipBatch batch, LocalDate requestedDate) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime start = batch.getRegistrationStartDate();
        LocalDateTime end = batch.getRegistrationEndDate();
        LocalDateTime latest = end == null || end.isAfter(now) ? now : end;

        if (requestedDate == null) {
            return latest;
        }
        if (requestedDate.isAfter(now.toLocalDate())) {
            throw new IllegalArgumentException("Registration date cannot be in the future");
        }
        if (start != null && requestedDate.isBefore(start.toLocalDate())
                || end != null && requestedDate.isAfter(end.toLocalDate())) {
            throw new IllegalArgumentException("Registration date must be between the batch's registration dates ("
                    + (start != null ? start.toLocalDate() : "start") + " to "
                    + (end != null ? end.toLocalDate() : "end") + ")");
        }
        LocalDateTime time = requestedDate.atTime(now.toLocalTime());
        if (start != null && time.isBefore(start)) {
            time = start;
        }
        if (time.isAfter(latest)) {
            time = latest;
        }
        return time;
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