package internship_registration.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Makes email problems visible. Emails (OTPs, approvals) are sent in the background, so the API answers
 * "sent" even when the mail server refuses them; the only trace used to be one log line.
 *  - At startup: logs one clear line, "Mail: OK ..." or "Mail: emails will NOT be delivered ... Fix: ...".
 *  - Super admin: GET /api/admin/mail/status (login check) and POST /api/admin/mail/test?to=... (sends a real
 *    test email now and returns the exact error and the fix).
 * The password is never logged or returned.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MailHealthService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.host:}")
    private String host;

    @Value("${spring.mail.port:0}")
    private int port;

    @Value("${spring.mail.username:}")
    private String username;

    @Value("${spring.mail.password:}")
    private String password;

    @Value("${app.mail.from:}")
    private String from;

    @Value("${app.mail.from-name:Ficus Internship Portal}")
    private String fromName;

    /** Runs once the app has started, on its own thread so it never delays startup. */
    @EventListener(ApplicationReadyEvent.class)
    public void checkOnStartup() {
        Thread t = new Thread(() -> {
            Map<String, Object> r = status();
            if (Boolean.TRUE.equals(r.get("ok"))) {
                log.info("Mail: OK - logged in to {}:{} as {}; emails are sent from {}", host, port, username, from);
            } else {
                log.error("Mail: emails will NOT be delivered. Problem: {} Fix: {}", r.get("error"), r.get("fix"));
            }
        }, "mail-startup-check");
        t.setDaemon(true);
        t.start();
    }

    /** Connects and logs in to the mail server without sending anything. */
    public Map<String, Object> status() {
        Map<String, Object> missing = missingSettings();
        if (missing != null) {
            return missing;
        }
        try {
            if (mailSender instanceof JavaMailSenderImpl impl) {
                impl.testConnection();
            }
            return result(true, null, null);
        } catch (Exception e) {
            return explain(e);
        }
    }

    /** Sends a real test email now (not in the background) and reports exactly what happened. */
    public Map<String, Object> sendTest(String to) {
        if (to == null || !to.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new IllegalArgumentException("Give a valid email address in 'to'");
        }
        Map<String, Object> missing = missingSettings();
        if (missing != null) {
            return missing;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from, fromName);
            helper.setTo(to.trim());
            helper.setSubject("Test email from " + fromName);
            helper.setText("This is a test email from the internship portal. If you can read this, email sending works.");
            mailSender.send(message);
            Map<String, Object> r = result(true, null, null);
            r.put("message", "The mail server accepted the email for " + to.trim()
                    + ". If it does not arrive within a few minutes, check spam, then the provider's logs "
                    + "(ZeptoMail: Reports > Email logs shows whether it was delivered, bounced or blocked).");
            return r;
        } catch (Exception e) {
            return explain(e);
        }
    }

    private Map<String, Object> missingSettings() {
        if (password == null || password.isBlank()) {
            return result(false, "MAIL_PASSWORD is not set, so the app cannot log in to " + host + ".",
                    "Put the SMTP password in MAIL_PASSWORD (in .env on the server), then restart the backend. "
                            + "ZeptoMail: Mail Agents > your agent > SMTP/API > SMTP tab.");
        }
        if (from == null || from.isBlank()) {
            return result(false, "MAIL_FROM is empty.", "Set MAIL_FROM to " + username + " and restart.");
        }
        return null;
    }

    // Turns the mail error into the cause and the fix, in plain words
    private Map<String, Object> explain(Exception e) {
        String all = messages(e);
        String low = all.toLowerCase(Locale.ROOT);
        String fix;
        if (low.contains("535") || low.contains("username and password not accepted")
                || low.contains("authenticationfailed") || low.contains("authentication failed")) {
            fix = "The mail server refused the login: MAIL_USERNAME / MAIL_PASSWORD are wrong or no longer valid. "
                    + "ZeptoMail: copy both from Mail Agents > your agent > SMTP/API > SMTP tab, as a pair (a 'shorter "
                    + "password' only works with the username generated for it, or with the From address; the long "
                    + "password works with the username emailapikey); check MAIL_HOST is your account's region "
                    + "(smtp.zeptomail.in for India accounts, smtp.zeptomail.com otherwise). Gmail: an App Password of "
                    + username + " with 2-Step Verification on. Then restart the backend.";
        } else if (low.contains("couldn't connect") || low.contains("connect timed out") || low.contains("timed out")
                || low.contains("connection refused") || low.contains("network is unreachable")
                || low.contains("unknownhost") || low.contains("unknown host")) {
            fix = "The server cannot reach " + host + ":" + port + ". Most hosting providers block outgoing mail ports "
                    + "by default. Ask your provider to open port " + port + " (outgoing), or try port 465: "
                    + "MAIL_PORT=465, MAIL_SSL=true, MAIL_STARTTLS=false. Test on the server with: "
                    + "curl -v telnet://" + host + ":" + port + " (\"Could not resolve host\" there = a DNS problem: "
                    + "check MAIL_HOST and the server's DNS settings).";
        } else if (low.contains("starttls")) {
            fix = host + ":" + port + " does not offer STARTTLS. For port 465 set MAIL_SSL=true and MAIL_STARTTLS=false; "
                    + "for port 587 keep MAIL_STARTTLS=true.";
        } else if (low.contains("553") || low.contains("550") || low.contains("sender") || low.contains("not owned")) {
            fix = "The mail server refused the sender address " + from + ". ZeptoMail: the domain of MAIL_FROM ("
                    + from.substring(from.indexOf('@') + 1) + ") must be added AND verified (DKIM + CNAME records in "
                    + "your DNS) in the same Mail Agent: ZeptoMail > Domains. Gmail: MAIL_FROM must be the account "
                    + "itself or a 'Send mail as' alias.";
        } else {
            fix = "Read the error above; it comes straight from the mail server.";
        }
        return result(false, all, fix);
    }

    private static String messages(Throwable e) {
        StringBuilder sb = new StringBuilder();
        Throwable t = e;
        int guard = 0;
        while (t != null && guard++ < 8) {
            if (t.getMessage() != null && sb.indexOf(t.getMessage()) < 0) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage().trim());
            }
            Throwable next = (t instanceof MessagingException me && me.getNextException() != null)
                    ? me.getNextException() : t.getCause();
            t = (next == t) ? null : next;
        }
        return sb.length() > 0 ? sb.toString() : e.getClass().getSimpleName();
    }

    private Map<String, Object> result(boolean ok, String error, String fix) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", ok);
        r.put("host", host);
        r.put("port", port);
        r.put("username", username);
        r.put("from", from);
        if (error != null) r.put("error", error);
        if (fix != null) r.put("fix", fix);
        return r;
    }
}