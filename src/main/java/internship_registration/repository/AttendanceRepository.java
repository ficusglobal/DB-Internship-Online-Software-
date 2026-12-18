package internship_registration.repository;

import internship_registration.entity.Attendance;
import internship_registration.entity.InternshipRegistration;
import internship_registration.entity.enums.AttendanceStatus;
import internship_registration.entity.enums.RegistrationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AttendanceRepository extends JpaRepository<Attendance, Integer> {

    List<Attendance> findByBatchIdAndAttendanceDate(Integer batchId, LocalDate attendanceDate);

    List<Attendance> findByBatchIdAndAttendanceDateIn(Integer batchId, Collection<LocalDate> dates);

    Optional<Attendance> findByRegistrationIdAndAttendanceDate(String registrationId, LocalDate attendanceDate);

    List<Attendance> findByRegistrationIdOrderByAttendanceDateAsc(String registrationId);

    List<Attendance> findByRegistrationIdAndStatusOrderByAttendanceDateAsc(String registrationId, AttendanceStatus status);

    // Fetches student and user in one query
    @Query("select r from InternshipRegistration r join fetch r.student s join fetch s.user "
            + "where r.batchId = :batchId and r.status in :statuses")
    List<InternshipRegistration> findStudentsOfBatch(@Param("batchId") Integer batchId,
                                                     @Param("statuses") Collection<RegistrationStatus> statuses);

    @Query("select r from InternshipRegistration r where r.student.id = :studentId order by r.createdAt desc")
    List<InternshipRegistration> findRegistrationsOfStudent(@Param("studentId") String studentId);

    @Query("select a.registrationId, a.status, count(a), coalesce(sum(a.totalMinutes), 0) from Attendance a "
            + "where a.batchId = :batchId group by a.registrationId, a.status")
    List<Object[]> summarizeBatch(@Param("batchId") Integer batchId);

    @Query("select distinct a.attendanceDate from Attendance a where a.batchId = :batchId order by a.attendanceDate")
    List<LocalDate> findClassDates(@Param("batchId") Integer batchId);

    @Query("select count(distinct a.attendanceDate) from Attendance a where a.batchId = :batchId")
    long countClassDates(@Param("batchId") Integer batchId);

    @Query("select distinct a.registrationId from Attendance a where a.registrationId in :ids and a.status = :status")
    List<String> findWithPresentDays(@Param("ids") Collection<String> registrationIds,
                                     @Param("status") AttendanceStatus status);

    @Query(value = "select id, attendance_approved_at, attendance_approved_by from internship_registrations "
            + "where id in (:ids) and attendance_approved_at is not null", nativeQuery = true)
    List<Object[]> findApprovals(@Param("ids") Collection<String> registrationIds);

    @Modifying
    @Query(value = "update internship_registrations set attendance_approved_at = :at, attendance_approved_by = :by "
            + "where id in (:ids) and attendance_approved_at is null", nativeQuery = true)
    int approve(@Param("ids") Collection<String> registrationIds, @Param("at") LocalDateTime approvedAt,
                @Param("by") String approvedBy);

    @Modifying
    @Query(value = "update internship_registrations set attendance_approved_at = null, attendance_approved_by = null "
            + "where id in (:ids) and attendance_approved_at is not null", nativeQuery = true)
    int unapprove(@Param("ids") Collection<String> registrationIds);
}