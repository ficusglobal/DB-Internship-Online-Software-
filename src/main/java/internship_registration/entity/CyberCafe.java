package internship_registration.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "cyber_cafes")
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CyberCafe extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @OneToOne
    @JoinColumn(name = "user_id", referencedColumnName = "id", nullable = false)
    private User user;

    @Column(name = "shop_name", nullable = false, length = 255)
    private String shopName;

    @Column(name = "owner_name", nullable = false, length = 150)
    private String ownerName;

    @Column(columnDefinition = "TEXT")
    private String address;

    // false = waiting for super admin approval (or suspended); only verified cafes can register students
    @Column(name = "is_verified", nullable = false)
    @Builder.Default
    private Boolean isVerified = false;

    // When a super admin last approved or suspended the cafe, and who (users.id)
    @Column(name = "verified_at")
    private java.time.LocalDateTime verifiedAt;

    @Column(name = "verified_by", length = 36)
    private String verifiedBy;

    // Admin's note: why the cafe was suspended / not approved (shown to the cafe), or an approval remark
    @Column(name = "verification_note", length = 500)
    private String verificationNote;

    // Cash permission (separate from verification): only a super admin turns it on, with a limit for
    // cash the cafe may hold before settling
    @Column(name = "cash_allowed", nullable = false)
    @Builder.Default
    private Boolean cashAllowed = false;

    @Column(name = "cash_allowed_at")
    private java.time.LocalDateTime cashAllowedAt;

    @Column(name = "cash_allowed_by")
    private String cashAllowedBy;

    @Column(name = "cash_limit", precision = 10, scale = 2)
    private java.math.BigDecimal cashLimit;
}