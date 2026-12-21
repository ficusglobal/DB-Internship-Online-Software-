package internship_registration.security;

import internship_registration.exception.TooManyRequestsException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


@Component
public class LoginAttemptService {

    private static final int MAX_FAILURES_PER_IP_AND_ACCOUNT = 5;
    private static final int MAX_FAILURES_PER_ACCOUNT = 30;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Duration LOCK_TIME = Duration.ofMinutes(15);
    private static final int CLEAN_UP_ABOVE = 10_000;

    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    private static final class Counter {
        int failures;
        Instant windowStart;
        Instant lockedUntil;
    }

    /** Throws 429 when this account (from this IP, or overall) is locked. Call before checking the password. */
    public void checkAllowed(String account, String ip) {
        Instant now = Instant.now();
        long seconds = Math.max(secondsLocked(pairKey(account, ip), now), secondsLocked(accountKey(account), now));
        if (seconds > 0) {
            long minutes = (seconds + 59) / 60;
            throw new TooManyRequestsException(
                    "Too many wrong passwords. Please try again in " + minutes + " minute(s) or reset your password.");
        }
    }

    public void loginFailed(String account, String ip) {
        Instant now = Instant.now();
        addFailure(pairKey(account, ip), MAX_FAILURES_PER_IP_AND_ACCOUNT, now);
        addFailure(accountKey(account), MAX_FAILURES_PER_ACCOUNT, now);
        if (counters.size() > CLEAN_UP_ABOVE) {
            counters.entrySet().removeIf(e -> isExpired(e.getValue(), now));
        }
    }

    /** A correct password clears this IP's count; the account-wide count runs out by itself. */
    public void loginSucceeded(String account, String ip) {
        counters.remove(pairKey(account, ip));
    }

    private void addFailure(String key, int max, Instant now) {
        counters.compute(key, (k, c) -> {
            if (c == null || isExpired(c, now)) {
                c = new Counter();
                c.windowStart = now;
            }
            c.failures++;
            if (c.failures >= max) {
                c.lockedUntil = now.plus(LOCK_TIME);
                c.failures = 0;
                c.windowStart = now;
            }
            return c;
        });
    }

    private long secondsLocked(String key, Instant now) {
        Counter c = counters.get(key);
        if (c == null || c.lockedUntil == null || !c.lockedUntil.isAfter(now)) {
            return 0;
        }
        return Duration.between(now, c.lockedUntil).getSeconds();
    }

    // Expired = not locked any more and the counting window has passed
    private boolean isExpired(Counter c, Instant now) {
        boolean locked = c.lockedUntil != null && c.lockedUntil.isAfter(now);
        return !locked && c.windowStart.plus(WINDOW).isBefore(now);
    }

    private String accountKey(String account) {
        return account.trim().toLowerCase(Locale.ROOT);
    }

    private String pairKey(String account, String ip) {
        return accountKey(account) + "|" + ip;
    }
}