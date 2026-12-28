package internship_registration.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;


@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CyberCafeInfoResponse {
    private String cyberCafeId;
    private String shopName;
    private String ownerName;
    private String mobileNo;
    private String email;
    private String address;
    private Boolean isVerified;         // false = waiting for approval or suspended
    private LocalDateTime verifiedAt;   // when a super admin last approved / suspended it
    private String verificationNote;    // admin's note or reason
    private Boolean isActive;           // login account active
    private LocalDateTime joinedAt;
    private Boolean cashAllowed;            // super admin allowed this cafe to accept cash
    private java.math.BigDecimal cashLimit; // most cash it may hold before settling
    private java.math.BigDecimal unsettledCash; // cash taken and not yet handed over

    // Only in GET /api/admin/cyber-cafes
    private Long totalStudents;
    private Long paidStudents;
    private Long pendingStudents;
    private Long cancelledStudents;
}