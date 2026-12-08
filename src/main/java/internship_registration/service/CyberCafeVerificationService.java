package internship_registration.service;

import internship_registration.entity.CyberCafe;
import internship_registration.entity.User;
import internship_registration.repository.CyberCafeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.NoSuchElementException;


@Service
@RequiredArgsConstructor
@Slf4j
public class CyberCafeVerificationService {

    private static final int MAX_NOTE_LENGTH = 500;

    private final CyberCafeRepository cyberCafeRepository;
    private final EmailService emailService;

    @Transactional
    public void verify(String cafeId, String adminUserId, String note) {
        CyberCafe cafe = load(cafeId);
        if (Boolean.TRUE.equals(cafe.getIsVerified())) {
            return; // already approved: nothing changes and no second email
        }
        cafe.setIsVerified(true);
        cafe.setVerifiedAt(LocalDateTime.now());
        cafe.setVerifiedBy(adminUserId);
        cafe.setVerificationNote(clean(note));
        cafe.setUpdatedBy(adminUserId);
        cyberCafeRepository.save(cafe);

        mailAfterCommit(cafe.getUser(), "Your cyber cafe is approved",
                "Hello " + cafe.getOwnerName() + ",\n\n"
                        + "Your cyber cafe \"" + cafe.getShopName() + "\" has been approved on the Ficus Internship Portal.\n"
                        + "You can now log in and register students.\n\n"
                        + "Regards,\nFicus Internship Portal");
    }

    @Transactional
    public void unverify(String cafeId, String adminUserId, String reason) {
        CyberCafe cafe = load(cafeId);
        boolean wasVerified = Boolean.TRUE.equals(cafe.getIsVerified());
        String cleanReason = clean(reason);

        cafe.setIsVerified(false);
        cafe.setVerifiedAt(LocalDateTime.now());
        cafe.setVerifiedBy(adminUserId);
        cafe.setVerificationNote(cleanReason);
        cafe.setUpdatedBy(adminUserId);
        cyberCafeRepository.save(cafe);

        String what = wasVerified ? "has been suspended" : "was not approved";
        mailAfterCommit(cafe.getUser(), wasVerified ? "Your cyber cafe is suspended" : "Your cyber cafe was not approved",
                "Hello " + cafe.getOwnerName() + ",\n\n"
                        + "Your cyber cafe \"" + cafe.getShopName() + "\" " + what + " on the Ficus Internship Portal, "
                        + "so it cannot register new students for now.\n"
                        + (cleanReason != null ? "Reason: " + cleanReason + "\n" : "")
                        + "\nPlease contact the portal team if you have questions.\n\n"
                        + "Regards,\nFicus Internship Portal");
    }

    private CyberCafe load(String cafeId) {
        return cyberCafeRepository.findByIdWithUser(cafeId)
                .orElseThrow(() -> new NoSuchElementException("Cyber cafe not found: " + cafeId));
    }

    private static String clean(String note) {
        if (note == null || note.isBlank()) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.length() > MAX_NOTE_LENGTH) {
            throw new IllegalArgumentException("Note can be at most " + MAX_NOTE_LENGTH + " characters");
        }
        return trimmed;
    }

    // The email goes out only after the change is saved; a mail problem never undoes the approval
    private void mailAfterCommit(User user, String subject, String text) {
        if (user == null || user.getEmail() == null) {
            return;
        }
        Runnable send = () -> {
            try {
                emailService.sendNotice(user.getEmail(), subject, text);
            } catch (Exception e) {
                log.warn("Could not send the cyber cafe approval email: {}", e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }
}