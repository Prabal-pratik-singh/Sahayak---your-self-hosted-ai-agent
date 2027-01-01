package com.sahayak.auth;

import com.sahayak.common.SystemMailService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class AuthService {

    private static final Duration TOKEN_LIFETIME = Duration.ofDays(30);
    private static final Duration RESET_LIFETIME = Duration.ofHours(1);

    /**
     * Guessing guard: wrong passwords allowed per ATTEMPT_WINDOW. Counted for one
     * email FROM ONE VISITOR, never for the email alone: otherwise anyone who
     * knows your email could lock you out by typing wrong passwords for it.
     */
    private static final int MAX_FAILED_LOGINS = 10;
    /** And for one visitor across all emails, so nobody can try one password on many accounts. */
    private static final int MAX_FAILED_LOGINS_PER_VISITOR = 50;
    /** Reset emails to one inbox: a few per visitor, and a cap for everyone together. */
    private static final int MAX_RESET_EMAILS = 3;
    private static final int MAX_RESET_EMAILS_PER_INBOX = 10;
    private static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(15);

    private final AttemptLimiter failedLogins = new AttemptLimiter(ATTEMPT_WINDOW);
    private final AttemptLimiter resetEmails = new AttemptLimiter(ATTEMPT_WINDOW);

    private final UserRepository userRepository;
    private final AuthTokenRepository tokenRepository;
    private final PasswordResetTokenRepository resetRepository;
    private final SystemMailService systemMail;
    private final PasswordEncoder passwordEncoder;
    private final boolean allowSignups;
    private final String frontendUrl;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserRepository userRepository,
                       AuthTokenRepository tokenRepository,
                       PasswordResetTokenRepository resetRepository,
                       SystemMailService systemMail,
                       PasswordEncoder passwordEncoder,
                       @Value("${app.allow-signups:true}") boolean allowSignups,
                       @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.resetRepository = resetRepository;
        this.systemMail = systemMail;
        this.passwordEncoder = passwordEncoder;
        this.allowSignups = allowSignups;
        this.frontendUrl = frontendUrl;
    }

    public record AuthResult(String token, User user) {
    }

    public AuthResult register(String name, String email, String password) {
        // The very first account can always be created, so the owner can never lock themselves out.
        if (!allowSignups && userRepository.count() > 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Signups are disabled on this server.");
        }
        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
        }
        User user = new User();
        user.setEmail(normalizedEmail);
        user.setDisplayName(name.trim());
        user.setPasswordHash(passwordEncoder.encode(password));
        user = userRepository.save(user);
        return new AuthResult(issueToken(user), user);
    }

    /** @param visitor where the request comes from, see {@link com.sahayak.common.ClientAddress} */
    public AuthResult login(String email, String password, String visitor) {
        String guesser = emailKey(email) + visitor;
        // Both tries are taken before the slow password check, so a burst of
        // guesses sent at the same moment can't slip past the limit.
        if (!failedLogins.take(guesser, MAX_FAILED_LOGINS)
                || !failedLogins.take(visitor, MAX_FAILED_LOGINS_PER_VISITOR)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many wrong passwords — wait 15 minutes, or use \"Forgot password\".");
        }
        Optional<User> match = userRepository.findByEmailIgnoreCase(email.trim())
                .filter(u -> passwordEncoder.matches(password, u.getPasswordHash()));
        if (match.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong email or password.");
        }
        failedLogins.clear(guesser);
        failedLogins.giveBack(visitor); // the right password is not a failed try
        User user = match.get();
        if (user.isDisabled()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "This account has been disabled by the server owner.");
        }
        return new AuthResult(issueToken(user), user);
    }

    /** Returns the user a bearer token belongs to, if the token is valid and not expired. */
    public Optional<User> authenticate(String rawToken) {
        return tokenRepository.findByTokenHash(hash(rawToken))
                .filter(t -> t.getExpiresAt().isAfter(LocalDateTime.now()))
                .flatMap(t -> userRepository.findById(t.getUserId()))
                .filter(u -> !u.isDisabled())
                .map(this::touchLastSeen);
    }

    /** Stamps activity for the admin panel's "online now" — at most one write per minute per user. */
    private User touchLastSeen(User user) {
        LocalDateTime now = LocalDateTime.now();
        if (user.getLastSeenAt() == null || user.getLastSeenAt().isBefore(now.minusMinutes(1))) {
            user.setLastSeenAt(now);
            try {
                userRepository.save(user);
            } catch (Exception e) {
                /* a failed heartbeat must never fail the request */
            }
        }
        return user;
    }

    /**
     * "Forgot password": if the server has a system mailbox, a reset link is
     * emailed (the response never reveals whether the account exists). Without
     * a mailbox we say so honestly — the owner can still hand out a reset
     * link from the admin panel.
     */
    public String requestReset(String email, String visitor) {
        if (!systemMail.configured()) {
            return "This server cannot send reset emails. Ask the server owner to generate a "
                    + "reset link for you (Settings → Admin), or to set APP_MAIL_* on the server.";
        }
        String reply = "If an account exists for that email, a reset link is on its way. It expires in 1 hour.";
        // Per visitor first, so a stranger can't use up the owner's own reset emails.
        if (!resetEmails.take(emailKey(email) + visitor, MAX_RESET_EMAILS)
                || !resetEmails.take(emailKey(email), MAX_RESET_EMAILS_PER_INBOX)) {
            return reply; // same answer as always: never reveal anything about the account
        }
        userRepository.findByEmailIgnoreCase(email.trim())
                .filter(u -> !u.isDisabled())
                .ifPresent(user -> systemMail.sendPasswordReset(user.getEmail(), createResetLink(user)));
        return reply;
    }

    /** One-time reset link for a user — also used by the admin panel directly. */
    public String createResetLink(User user) {
        resetRepository.deleteByUserId(user.getId()); // one active token per user
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        PasswordResetToken record = new PasswordResetToken();
        record.setUserId(user.getId());
        record.setTokenHash(hash(token));
        record.setExpiresAt(LocalDateTime.now().plus(RESET_LIFETIME));
        resetRepository.save(record);
        return frontendUrl + "/?reset=" + token;
    }

    /** Sets a new password from a reset token and logs out every session of that user. */
    public void resetPassword(String rawToken, String newPassword) {
        PasswordResetToken token = resetRepository.findByTokenHash(hash(rawToken))
                .filter(t -> t.getExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "This reset link is invalid or has expired. Request a new one."));
        User user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No such account."));
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        resetRepository.delete(token);
        tokenRepository.deleteByUserId(user.getId());
        // We tell locked-out people to reset their password, so that has to unlock them.
        failedLogins.clearAll(emailKey(user.getEmail()));
    }

    public void logout(String rawToken) {
        tokenRepository.deleteByTokenHash(hash(rawToken));
    }

    private String issueToken(User user) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        AuthToken record = new AuthToken();
        record.setTokenHash(hash(token));
        record.setUserId(user.getId());
        record.setExpiresAt(LocalDateTime.now().plus(TOKEN_LIFETIME));
        tokenRepository.save(record);
        return token;
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Scheduled(fixedDelay = 21_600_000, initialDelay = 60_000)
    public void purgeExpiredTokens() {
        tokenRepository.deleteByExpiresAtBefore(LocalDateTime.now());
        resetRepository.deleteByExpiresAtBefore(LocalDateTime.now());
        failedLogins.prune();
        resetEmails.prune();
    }

    /** Start of every limiter key that belongs to one email. */
    private static String emailKey(String email) {
        return email.trim().toLowerCase() + "|";
    }
}
