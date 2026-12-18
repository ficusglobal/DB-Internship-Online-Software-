package internship_registration.service;

import internship_registration.dto.*;
import internship_registration.entity.*;
import internship_registration.entity.enums.AttendanceSource;
import internship_registration.entity.enums.AttendanceStatus;
import internship_registration.entity.enums.RegistrationStatus;
import internship_registration.exception.ResourceInUseException;
import internship_registration.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;


@Slf4j
@Service
@RequiredArgsConstructor
public class AttendanceService {

    static final Set<RegistrationStatus> PAID_STATUSES =
            EnumSet.of(RegistrationStatus.ENROLLED, RegistrationStatus.IN_PROGRESS, RegistrationStatus.COMPLETED);
    private static final String NOT_MARKED = "NOT_MARKED";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    // Row of internship_registrations.attendance_approved_at / attendance_approved_by
    private record Approval(LocalDateTime approvedAt, String approvedBy) {
    }

    private final AttendanceRepository attendanceRepository;
    private final InternshipRegistrationRepository registrationRepository;
    private final InternshipBatchRepository batchRepository;
    private final CollegeRepository collegeRepository;
    private final StudentRepository studentRepository;
    private final UserRepository userRepository;
    private final MajorSubjectRepository majorSubjectRepository;
    private final AttendanceFileReader fileReader;

    @Transactional
    public AttendanceImportResponse importList(Integer batchId, LocalDate date, MultipartFile file, String callerUserId) {
        InternshipBatch batch = requireBatch(batchId);
        requireDate(date);
        Map<String, AttendanceFileReader.Entry> byEmail = fileReader.read(file);
        if (byEmail.isEmpty()) {
            throw new IllegalArgumentException("No email addresses found in the file");
        }

        List<InternshipRegistration> students = attendanceRepository.findStudentsOfBatch(batchId, PAID_STATUSES);
        Map<String, Attendance> existing = attendanceRepository.findByBatchIdAndAttendanceDate(batchId, date).stream()
                .collect(Collectors.toMap(Attendance::getRegistrationId, Function.identity()));
        Map<String, Approval> approved = approvals(ids(students));

        int present = 0, absent = 0, keptManual = 0, locked = 0;
        List<Attendance> toSave = new ArrayList<>();
        for (InternshipRegistration reg : students) {
            Attendance row = existing.get(reg.getId());
            boolean isLocked = approved.containsKey(reg.getId());
            boolean isManual = row != null && row.getSource() == AttendanceSource.MANUAL;
            if (isLocked || isManual) {
                if (isLocked) {
                    locked++;
                } else {
                    keptManual++;
                }
                if (row != null && row.getStatus() == AttendanceStatus.PRESENT) {
                    present++;
                } else if (row != null) {
                    absent++;
                }
                continue;
            }
            if (row == null) {
                row = newRow(reg, date);
            }
            AttendanceFileReader.Entry entry = byEmail.get(normalizeEmail(reg.getStudent().getUser().getEmail()));
            if (entry != null) {
                // No times in the file: use the batch class time
                LocalTime in = entry.timeIn() != null ? entry.timeIn().withNano(0) : batch.getClassStartTime();
                LocalTime out = entry.timeOut() != null ? entry.timeOut().withNano(0) : batch.getClassEndTime();
                row.setStatus(AttendanceStatus.PRESENT);
                row.setTimeIn(in);
                row.setTimeOut(out);
                row.setTotalMinutes(entry.minutes() != null ? entry.minutes() : minutesBetween(in, out));
                present++;
            } else {
                row.setStatus(AttendanceStatus.ABSENT);
                clearTimes(row);
                absent++;
            }
            row.setSource(AttendanceSource.IMPORT);
            stamp(row, callerUserId);
            toSave.add(row);
        }
        attendanceRepository.saveAll(toSave);

        log.info("Attendance uploaded for batch {} on {}: {} present, {} absent, {} manual kept, {} locked",
                batchId, date, present, absent, keptManual, locked);
        return new AttendanceImportResponse(present, absent, keptManual, locked);
    }

    /** All paid students of a batch on one date. */
    @Transactional(readOnly = true)
    public List<AttendanceStudentRow> listForDate(Integer batchId, LocalDate date) {
        requireBatch(batchId);
        if (date == null) {
            throw new IllegalArgumentException("date is required");
        }
        List<InternshipRegistration> students = attendanceRepository.findStudentsOfBatch(batchId, PAID_STATUSES);
        Map<String, Attendance> rows = attendanceRepository.findByBatchIdAndAttendanceDate(batchId, date).stream()
                .collect(Collectors.toMap(Attendance::getRegistrationId, Function.identity()));
        Map<String, Approval> approved = approvals(ids(students));
        Map<Integer, College> colleges = colleges(students);
        return students.stream()
                .map(r -> toRow(r, rows.get(r.getId()), colleges, approved.containsKey(r.getId())))
                .toList();
    }

    /** Change one student's attendance on one date. */
    @Transactional
    public AttendanceStudentRow update(String registrationId, LocalDate date, AttendanceUpdateRequest request,
                                       String callerUserId) {
        requireDate(date);
        if (request == null) {
            throw new IllegalArgumentException("Nothing to change");
        }
        InternshipRegistration reg = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new NoSuchElementException("Student registration not found"));
        if (!PAID_STATUSES.contains(reg.getStatus())) {
            throw new IllegalArgumentException("Attendance can only be marked for students who have paid");
        }
        if (!approvals(List.of(registrationId)).isEmpty()) {
            throw new ResourceInUseException(
                    "Attendance of this student is approved and locked. Unapprove it first to make changes.");
        }
        Attendance row = attendanceRepository.findByRegistrationIdAndAttendanceDate(registrationId, date)
                .orElseGet(() -> newRow(reg, date));

        boolean timesGiven = request.timeIn() != null || request.timeOut() != null || request.totalMinutes() != null;
        AttendanceStatus status = request.status() != null ? request.status()
                : (timesGiven || row.getStatus() == null ? AttendanceStatus.PRESENT : row.getStatus());
        row.setStatus(status);
        if (status == AttendanceStatus.ABSENT) {
            if (timesGiven) {
                throw new IllegalArgumentException("An absent student cannot have time in, time out or hours");
            }
            clearTimes(row);
        } else {
            boolean timesChanged = false;
            if (request.timeIn() != null) {
                row.setTimeIn(request.timeIn().withNano(0));
                timesChanged = true;
            }
            if (request.timeOut() != null) {
                row.setTimeOut(request.timeOut().withNano(0));
                timesChanged = true;
            }
            if (row.getTimeIn() != null && row.getTimeOut() != null && row.getTimeOut().isBefore(row.getTimeIn())) {
                throw new IllegalArgumentException("Time out must be after time in");
            }
            if (request.totalMinutes() != null) {
                row.setTotalMinutes(request.totalMinutes());
            } else if (timesChanged && row.getTimeIn() != null && row.getTimeOut() != null) {
                row.setTotalMinutes(minutesBetween(row.getTimeIn(), row.getTimeOut()));
            }
        }
        if (request.remark() != null) {
            row.setRemark(request.remark().isBlank() ? null : request.remark().trim());
        }
        markManual(row, callerUserId);
        attendanceRepository.save(row);
        return toRow(reg, row, colleges(List.of(reg)), false);
    }

    /** Save the attendance form of many students for one date. */
    @Transactional
    public AttendanceBulkResponse bulkMark(AttendanceBulkRequest request, String callerUserId) {
        InternshipBatch batch = requireBatch(request.batchId());
        LocalDate date = request.date();
        requireDate(date);
        LocalTime classIn = batch.getClassStartTime();
        LocalTime classOut = batch.getClassEndTime();

        Map<String, InternshipRegistration> students = attendanceRepository
                .findStudentsOfBatch(batch.getId(), PAID_STATUSES).stream()
                .collect(Collectors.toMap(InternshipRegistration::getId, Function.identity()));
        Map<String, Approval> approved = approvals(students.keySet());

        // Validate every row before saving anything
        Set<String> seen = new HashSet<>();
        List<AttendanceBulkResponse.Skipped> skipped = new ArrayList<>();
        List<AttendanceBulkRequest.Entry> toApply = new ArrayList<>();
        for (AttendanceBulkRequest.Entry e : request.entries()) {
            String id = e.registrationId().trim();
            if (!seen.add(id)) {
                throw new IllegalArgumentException("The same student is in the list twice: " + id);
            }
            InternshipRegistration reg = students.get(id);
            if (reg == null) {
                skipped.add(new AttendanceBulkResponse.Skipped(id, "Not a paid student of this batch"));
                continue;
            }
            if (approved.containsKey(id)) {
                skipped.add(new AttendanceBulkResponse.Skipped(id, "Attendance is approved and locked"));
                continue;
            }
            if (e.status() == AttendanceStatus.PRESENT) {
                LocalTime in = e.timeIn() != null ? e.timeIn() : classIn;
                LocalTime out = e.timeOut() != null ? e.timeOut() : classOut;
                if (in != null && out != null && out.isBefore(in)) {
                    throw new IllegalArgumentException("Time out must be after time in for "
                            + reg.getStudent().getUser().getName());
                }
            }
            toApply.add(e);
        }

        Map<String, Attendance> existing = attendanceRepository.findByBatchIdAndAttendanceDate(batch.getId(), date)
                .stream().collect(Collectors.toMap(Attendance::getRegistrationId, Function.identity()));
        List<Attendance> rows = new ArrayList<>();
        for (AttendanceBulkRequest.Entry e : toApply) {
            String id = e.registrationId().trim();
            Attendance row = existing.get(id);
            if (row == null) {
                row = newRow(students.get(id), date);
            }
            row.setStatus(e.status());
            if (e.status() == AttendanceStatus.PRESENT) {
                LocalTime in = e.timeIn() != null ? e.timeIn().withNano(0) : classIn;
                LocalTime out = e.timeOut() != null ? e.timeOut().withNano(0) : classOut;
                row.setTimeIn(in);
                row.setTimeOut(out);
                row.setTotalMinutes(e.totalMinutes() != null ? e.totalMinutes() : minutesBetween(in, out));
            } else {
                clearTimes(row);
            }
            row.setRemark(e.remark() == null || e.remark().isBlank() ? null : e.remark().trim());
            markManual(row, callerUserId);
            rows.add(row);
        }
        attendanceRepository.saveAll(rows);
        log.info("Bulk attendance for batch {} on {}: {} saved, {} skipped", batch.getId(), date, rows.size(), skipped.size());
        return new AttendanceBulkResponse(rows.size(), skipped);
    }

    @Transactional(readOnly = true)
    public AttendanceSummaryResponse summary(Integer batchId) {
        requireBatch(batchId);
        List<InternshipRegistration> students = attendanceRepository.findStudentsOfBatch(batchId, PAID_STATUSES);
        Map<String, long[]> totals = new HashMap<>();   // [presentDays, absentDays, presentMinutes]
        for (Object[] r : attendanceRepository.summarizeBatch(batchId)) {
            long[] t = totals.computeIfAbsent((String) r[0], k -> new long[3]);
            long days = ((Number) r[2]).longValue();
            if (r[1] == AttendanceStatus.PRESENT) {
                t[0] = days;
                t[2] = ((Number) r[3]).longValue();
            } else {
                t[1] = days;
            }
        }
        Map<String, Approval> approvals = approvals(ids(students));
        Map<Integer, College> colleges = colleges(students);
        List<AttendanceSummaryRow> rows = students.stream()
                .map(r -> {
                    long[] t = totals.getOrDefault(r.getId(), new long[3]);
                    Approval a = approvals.get(r.getId());
                    User u = r.getStudent().getUser();
                    return new AttendanceSummaryRow(r.getId(), r.getStudent().getRegistrationNumber(), u.getName(),
                            u.getEmail(), u.getMobileNo(), collegeName(colleges, r), t[0], t[1], t[2],
                            a != null, a == null ? null : a.approvedAt());
                })
                .toList();
        return new AttendanceSummaryResponse(attendanceRepository.countClassDates(batchId), rows);
    }

    /** Every class date of one student, including dates not marked. */
    @Transactional(readOnly = true)
    public StudentAttendanceDetailResponse studentDetail(String registrationId) {
        InternshipRegistration reg = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new NoSuchElementException("Student registration not found"));
        InternshipBatch batch = batchRepository.findById(reg.getBatchId()).orElse(null);
        Approval approval = approvals(List.of(registrationId)).get(registrationId);

        Map<LocalDate, Attendance> byDate = new HashMap<>();
        for (Attendance a : attendanceRepository.findByRegistrationIdOrderByAttendanceDateAsc(registrationId)) {
            byDate.put(a.getAttendanceDate(), a);
        }
        TreeSet<LocalDate> dates = new TreeSet<>(attendanceRepository.findClassDates(reg.getBatchId()));
        dates.addAll(byDate.keySet());

        Set<String> userIds = new HashSet<>();
        byDate.values().forEach(a -> userIds.add(a.getUpdatedBy()));
        if (approval != null) {
            userIds.add(approval.approvedBy());
        }
        Map<String, String> names = userNames(userIds);

        boolean anyPresent = false;
        List<StudentAttendanceDetailResponse.Day> days = new ArrayList<>();
        for (LocalDate date : dates) {
            Attendance a = byDate.get(date);
            if (a == null) {
                days.add(new StudentAttendanceDetailResponse.Day(date, NOT_MARKED, null, null, null, null, null, null, null));
                continue;
            }
            anyPresent |= a.getStatus() == AttendanceStatus.PRESENT;
            days.add(new StudentAttendanceDetailResponse.Day(date, a.getStatus().name(), a.getTimeIn(), a.getTimeOut(),
                    a.getTotalMinutes(), a.getSource().name(), a.getRemark(), names.get(a.getUpdatedBy()), a.getUpdatedAt()));
        }

        String blocked = null;
        if (approval != null) {
            blocked = "Already approved";
        } else if (!PAID_STATUSES.contains(reg.getStatus())) {
            blocked = "Student has not paid";
        } else if (notEnded(batch, LocalDate.now()) != null) {
            blocked = notEnded(batch, LocalDate.now());
        } else if (!anyPresent) {
            blocked = "No present days yet";
        }
        return new StudentAttendanceDetailResponse(registrationId, approval != null,
                approval == null ? null : approval.approvedAt(),
                approval == null ? null : names.get(approval.approvedBy()),
                blocked == null, blocked, days);
    }

    /** Approve students; each one that cannot be approved is skipped with the reason. */
    @Transactional
    public AttendanceApprovalResponse approve(List<String> registrationIds, String callerUserId) {
        List<String> ids = cleanIds(registrationIds);
        Map<String, InternshipRegistration> regs = registrationRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(InternshipRegistration::getId, Function.identity()));
        Map<String, Approval> alreadyApproved = approvals(ids);
        Set<String> withPresentDays = new HashSet<>(attendanceRepository.findWithPresentDays(ids, AttendanceStatus.PRESENT));
        Map<Integer, InternshipBatch> batches = batchRepository
                .findAllById(regs.values().stream().map(InternshipRegistration::getBatchId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(InternshipBatch::getId, Function.identity()));
        LocalDate today = LocalDate.now();

        List<String> done = new ArrayList<>();
        List<AttendanceApprovalResponse.Skipped> skipped = new ArrayList<>();
        for (String id : ids) {
            InternshipRegistration reg = regs.get(id);
            String reason = null;
            if (reg == null) {
                reason = "Student registration not found";
            } else if (!PAID_STATUSES.contains(reg.getStatus())) {
                reason = "Student has not paid";
            } else if (notEnded(batches.get(reg.getBatchId()), today) != null) {
                reason = notEnded(batches.get(reg.getBatchId()), today);
            } else if (alreadyApproved.containsKey(id)) {
                reason = "Already approved";
            } else if (!withPresentDays.contains(id)) {
                reason = "No present days yet";
            }
            if (reason != null) {
                skipped.add(new AttendanceApprovalResponse.Skipped(id, reason));
            } else {
                done.add(id);
            }
        }
        if (!done.isEmpty()) {
            attendanceRepository.approve(done, LocalDateTime.now(), callerUserId);
        }
        log.info("Attendance approved for {} students ({} skipped)", done.size(), skipped.size());
        return new AttendanceApprovalResponse(done, skipped);
    }

    /** Remove approval so the attendance can be edited again. */
    @Transactional
    public AttendanceApprovalResponse unapprove(List<String> registrationIds) {
        List<String> ids = cleanIds(registrationIds);
        Map<String, Approval> approved = approvals(ids);
        List<String> done = ids.stream().filter(approved::containsKey).toList();
        List<AttendanceApprovalResponse.Skipped> skipped = ids.stream().filter(id -> !approved.containsKey(id))
                .map(id -> new AttendanceApprovalResponse.Skipped(id, "Not approved")).toList();
        if (!done.isEmpty()) {
            attendanceRepository.unapprove(done);
        }
        log.info("Attendance unapproved for {} students", done.size());
        return new AttendanceApprovalResponse(done, skipped);
    }

    /** Super admin preview of a log, approved or not. */
    @Transactional(readOnly = true)
    public AttendanceLogResponse logForAdmin(String registrationId) {
        InternshipRegistration reg = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new NoSuchElementException("Student registration not found"));
        return buildLog(reg);
    }

    /** Student's own log, only after approval. */
    @Transactional(readOnly = true)
    public AttendanceLogResponse logForStudent(String registrationId, String callerUserId) {
        return buildLog(requireOwnApproved(registrationId, callerUserId));
    }

    /** Student's paid internships with download status. */
    @Transactional(readOnly = true)
    public List<StudentAttendanceLogItem> myLogs(String callerUserId) {
        Student student = studentRepository.findByUser_Id(callerUserId)
                .orElseThrow(() -> new NoSuchElementException("Student profile not found"));
        List<InternshipRegistration> regs = attendanceRepository.findRegistrationsOfStudent(student.getId()).stream()
                .filter(r -> PAID_STATUSES.contains(r.getStatus())).toList();
        Map<String, Approval> approvals = approvals(ids(regs));
        Map<Integer, InternshipBatch> batches = batchRepository
                .findAllById(regs.stream().map(InternshipRegistration::getBatchId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(InternshipBatch::getId, Function.identity()));
        return regs.stream().map(r -> {
            InternshipBatch b = batches.get(r.getBatchId());
            Approval a = approvals.get(r.getId());
            return new StudentAttendanceLogItem(r.getId(),
                    b == null || b.getCourse() == null ? null : b.getCourse().getName(),
                    b == null ? null : b.getBatchName(), a != null, a == null ? null : a.approvedAt());
        }).toList();
    }

    private InternshipRegistration requireOwnApproved(String registrationId, String callerUserId) {
        InternshipRegistration reg = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new NoSuchElementException("Internship registration not found"));
        if (reg.getStudent() == null || reg.getStudent().getUser() == null
                || !callerUserId.equals(reg.getStudent().getUser().getId())) {
            throw new AccessDeniedException("This attendance log belongs to another student");
        }
        if (approvals(List.of(registrationId)).isEmpty()) {
            throw new ResourceInUseException(
                    "Your attendance log is not approved yet. You can download it after it is approved.");
        }
        return reg;
    }

    private AttendanceLogResponse buildLog(InternshipRegistration reg) {
        Student s = reg.getStudent();
        User u = s.getUser();
        College college = s.getCollegeId() == null ? null : collegeRepository.findById(s.getCollegeId()).orElse(null);
        InternshipBatch batch = batchRepository.findById(reg.getBatchId()).orElse(null);
        InternshipCourse course = batch == null ? null : batch.getCourse();
        Approval approval = approvals(List.of(reg.getId())).get(reg.getId());

        List<Attendance> presentDays = attendanceRepository
                .findByRegistrationIdAndStatusOrderByAttendanceDateAsc(reg.getId(), AttendanceStatus.PRESENT);
        List<AttendanceLogResponse.Entry> entries = presentDays.stream()
                .map(a -> new AttendanceLogResponse.Entry(a.getAttendanceDate(), a.getTimeIn(), a.getTimeOut(),
                        a.getTotalMinutes(), a.getRemark()))
                .toList();
        // Annexure VII: Programme = department, Department = major subject
        String programme = s.getDepartment();
        if (s.getDepartmentOther() != null && !s.getDepartmentOther().isBlank()
                && (programme == null || programme.equalsIgnoreCase("other") || programme.equalsIgnoreCase("others"))) {
            programme = s.getDepartmentOther();
        }
        String majorSubject = s.getMajorSubject();
        if ((majorSubject == null || majorSubject.isBlank()) && s.getMajorSubjectId() != null) {
            majorSubject = majorSubjectRepository.findById(s.getMajorSubjectId()).map(MajorSubject::getName).orElse(null);
        }
        return new AttendanceLogResponse(reg.getId(), u.getName(), programme, majorSubject,
                college == null ? null : college.getName(), s.getCollegeRollNumber(), s.getRegistrationNumber(),
                course == null ? null : course.getName(), course == null ? null : course.getCode(),
                batch == null ? null : batch.getBatchName(),
                batch == null ? null : batch.getStartDate(), batch == null ? null : batch.getEndDate(),
                batch == null ? null : batch.getSupervisorName(),
                approval != null, approval == null ? null : approval.approvedAt(), entries);
    }

    /** Approved students among the given registration ids. */
    private Map<String, Approval> approvals(Collection<String> registrationIds) {
        if (registrationIds == null || registrationIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Approval> map = new HashMap<>();
        for (Object[] row : attendanceRepository.findApprovals(registrationIds)) {
            map.put((String) row[0], new Approval(toDateTime(row[1]), (String) row[2]));
        }
        return map;
    }

    private static LocalDateTime toDateTime(Object value) {
        if (value instanceof LocalDateTime ldt) {
            return ldt;
        }
        if (value instanceof Timestamp ts) {
            return ts.toLocalDateTime();
        }
        return null;
    }

    /** null if the batch has ended, otherwise why approval is not allowed yet. */
    private static String notEnded(InternshipBatch batch, LocalDate today) {
        if (batch == null || batch.getEndDate() == null) {
            return "The batch has no end date. Set the batch end date first";
        }
        if (!batch.getEndDate().isBefore(today)) {
            return "The internship ends on " + batch.getEndDate().format(DAY) + ". Attendance can be approved after that";
        }
        return null;
    }

    private InternshipBatch requireBatch(Integer batchId) {
        if (batchId == null) {
            throw new IllegalArgumentException("batchId is required");
        }
        return batchRepository.findById(batchId).orElseThrow(() -> new NoSuchElementException("Batch not found"));
    }

    private static void requireDate(LocalDate date) {
        if (date == null) {
            throw new IllegalArgumentException("date is required");
        }
        if (date.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Attendance cannot be marked for a future date (" + date.format(DAY) + ")");
        }
    }

    private static Attendance newRow(InternshipRegistration reg, LocalDate date) {
        Attendance row = new Attendance();
        row.setBatchId(reg.getBatchId());
        row.setAttendanceDate(date);
        row.setRegistrationId(reg.getId());
        return row;
    }

    private static void markManual(Attendance row, String callerUserId) {
        row.setSource(AttendanceSource.MANUAL);
        stamp(row, callerUserId);
    }

    /** created_by = first marker, updated_by = last editor. */
    private static void stamp(Attendance row, String callerUserId) {
        if (row.getId() == null) {
            row.setCreatedBy(callerUserId);
        }
        row.setUpdatedBy(callerUserId);
    }

    private static void clearTimes(Attendance row) {
        row.setTimeIn(null);
        row.setTimeOut(null);
        row.setTotalMinutes(null);
    }

    static Integer minutesBetween(LocalTime in, LocalTime out) {
        if (in == null || out == null || out.isBefore(in)) {
            return null;
        }
        return (int) Duration.between(in, out).toMinutes();
    }

    private static List<String> ids(List<InternshipRegistration> regs) {
        return regs.stream().map(InternshipRegistration::getId).toList();
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private AttendanceStudentRow toRow(InternshipRegistration r, Attendance a, Map<Integer, College> colleges,
                                       boolean approved) {
        User u = r.getStudent().getUser();
        return new AttendanceStudentRow(r.getId(), r.getStudent().getRegistrationNumber(), u.getName(), u.getEmail(), u.getMobileNo(),
                collegeName(colleges, r), r.getStudent().getCollegeRollNumber(),
                a == null ? NOT_MARKED : a.getStatus().name(),
                a == null ? null : a.getTimeIn(), a == null ? null : a.getTimeOut(),
                a == null ? null : a.getTotalMinutes(),
                a == null ? null : a.getSource().name(), a == null ? null : a.getRemark(), approved);
    }

    private Map<Integer, College> colleges(List<InternshipRegistration> regs) {
        Set<Integer> ids = regs.stream().map(r -> r.getStudent().getCollegeId()).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return collegeRepository.findAllById(ids).stream().collect(Collectors.toMap(College::getId, Function.identity()));
    }

    private static String collegeName(Map<Integer, College> colleges, InternshipRegistration r) {
        College c = colleges.get(r.getStudent().getCollegeId());
        return c == null ? null : c.getName();
    }

    private Map<String, String> userNames(Collection<String> userIds) {
        Set<String> ids = userIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        return userRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(User::getId, u -> u.getName() == null ? "" : u.getName()));
    }

    private static List<String> cleanIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("Select at least one student");
        }
        List<String> clean = ids.stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty())
                .distinct().toList();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Select at least one student");
        }
        return clean;
    }
}