package com.sahayak.common;

import com.sahayak.integrations.email.EmailService;
import com.sahayak.integrations.email.EmailSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The SERVER's own mailbox for system emails (today: password-reset links) —
 * completely separate from the per-user SMTP connections users add for the
 * agent to send AS THEM. Optional: when unconfigured, features that need it
 * say so honestly and the admin reset-link path still works.
 */
@Service
public class SystemMailService {

    private static final Logger log = LoggerFactory.getLogger(SystemMailService.class);

    private final EmailService emailService;
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final String from;

    public SystemMailService(EmailService emailService,
                             @Value("${app.mail.host:}") String host,
                             @Value("${app.mail.port:587}") int port,
                             @Value("${app.mail.username:}") String username,
                             @Value("${app.mail.password:}") String password,
                             @Value("${app.mail.from:}") String from) {
        this.emailService = emailService;
        this.host = host;
        this.port = port;
        this.username = username;
        this.password = password;
        this.from = from;
    }

    public boolean configured() {
        return !host.isBlank() && !username.isBlank() && !password.isBlank();
    }

    /** Sends a password-reset link; returns false when sending failed. */
    public boolean sendPasswordReset(String toEmail, String link) {
        try {
            emailService.send(new EmailSettings(host, port, username, password, from),
                    toEmail,
                    "Reset your Sahayak password",
                    """
                    Someone (hopefully you) asked to reset the password for this Sahayak account.

                    Open this link to choose a new password (valid for 1 hour):
                    %s

                    If you didn't ask for this, you can ignore this email — nothing changes.
                    """.formatted(link));
            return true;
        } catch (Exception e) {
            log.error("Could not send password-reset mail to {}: {}", toEmail, e.getMessage());
            return false;
        }
    }
}
