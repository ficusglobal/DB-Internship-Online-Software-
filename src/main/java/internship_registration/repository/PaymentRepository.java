package internship_registration.repository;

import internship_registration.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, String> {
    Optional<Payment> findByRazorpayOrderId(String razorpayOrderId);
    Optional<Payment> findByRegistrationId(String registrationId);

    boolean existsByReceiptNumber(String receiptNumber);

    List<Payment> findByRegistrationIdAndStatus(String registrationId, String status);

    // Cash a collector (cafe user) still holds: cash, paid, not settled
    @Query("select coalesce(sum(p.amount), 0) from Payment p where p.collectedBy = :userId "
            + "and p.paymentMethod = internship_registration.entity.enums.PaymentMethod.CASH "
            + "and p.status = 'PAID' and p.settledAt is null")
    java.math.BigDecimal sumUnsettledCash(@Param("userId") String userId);

    List<Payment> findByCollectedByAndPaymentMethodAndStatusAndSettledAtIsNull(
            String collectedBy, internship_registration.entity.enums.PaymentMethod method, String status);

    // Admin / cafe payment list: one row per payment with student, college, batch, collector and settlement.
    // Dates filter on the payment date (paid_at, or created_at for rows without it). Newest first, at most 2000 rows.
    // collectorType: SUPER_ADMIN or CYBER_CAFE (cash only). settled: true / false (cash only).
    @Query(value = "select p.id as paymentId, p.registration_id as registrationId, u.name as studentName, "
            + "s.registration_number as universityRegistrationNumber, c.code as collegeCode, b.batch_name as batchName, "
            + "p.amount as amount, p.payment_method as paymentMethod, p.status as status, p.receipt_number as receiptNumber, "
            + "coalesce(p.paid_at, p.created_at) as paidAt, p.collected_by as collectedBy, cu.name as collectedByName, "
            + "cc.id as cyberCafeId, cc.shop_name as cyberCafeName, p.settled_at as settledAt, "
            + "p.settlement_reference as settlementReference, p.notes as notes "
            + "from payments p "
            + "join internship_registrations r on r.id = p.registration_id "
            + "join students s on s.id = r.student_id "
            + "join users u on u.id = s.user_id "
            + "join colleges c on c.id = s.college_id "
            + "join internship_batches b on b.id = r.batch_id "
            + "left join users cu on cu.id = p.collected_by "
            + "left join cyber_cafes cc on cc.user_id = p.collected_by "
            + "where (:method is null or p.payment_method = :method) "
            + "and (:status is null or p.status = :status) "
            + "and (:collectedBy is null or p.collected_by = :collectedBy) "
            + "and (:cyberCafeId is null or cc.id = :cyberCafeId) "
            + "and (:collectorType is null "
            + "     or (:collectorType = 'CYBER_CAFE' and cc.id is not null) "
            + "     or (:collectorType = 'SUPER_ADMIN' and p.collected_by is not null and cc.id is null)) "
            + "and (:settled is null "
            + "     or (:settled = 'true' and p.payment_method = 'CASH' and p.settled_at is not null) "
            + "     or (:settled = 'false' and p.payment_method = 'CASH' and p.settled_at is null)) "
            + "and (:fromTime is null or coalesce(p.paid_at, p.created_at) >= :fromTime) "
            + "and (:toTimeExclusive is null or coalesce(p.paid_at, p.created_at) < :toTimeExclusive) "
            + "order by coalesce(p.paid_at, p.created_at) desc limit 2000",
            nativeQuery = true)
    List<AdminPaymentRow> findForAdmin(@Param("method") String method, @Param("status") String status,
                                       @Param("collectedBy") String collectedBy,
                                       @Param("cyberCafeId") String cyberCafeId,
                                       @Param("collectorType") String collectorType,
                                       @Param("settled") String settled,
                                       @Param("fromTime") LocalDateTime fromTime,
                                       @Param("toTimeExclusive") LocalDateTime toTimeExclusive);

    interface AdminPaymentRow {
        String getPaymentId();
        String getRegistrationId();
        String getStudentName();
        String getUniversityRegistrationNumber();
        String getCollegeCode();
        String getBatchName();
        java.math.BigDecimal getAmount();
        String getPaymentMethod();
        String getStatus();
        String getReceiptNumber();
        LocalDateTime getPaidAt();
        String getCollectedBy();
        String getCollectedByName();
        String getCyberCafeId();
        String getCyberCafeName();
        LocalDateTime getSettledAt();
        String getSettlementReference();
        String getNotes();
    }
}