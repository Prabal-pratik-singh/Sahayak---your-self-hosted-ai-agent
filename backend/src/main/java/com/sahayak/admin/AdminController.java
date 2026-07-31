package com.sahayak.admin;

import com.sahayak.auth.AuthService;
import com.sahayak.auth.AuthTokenRepository;
import com.sahayak.auth.AuthenticatedUser;
import com.sahayak.auth.User;
import com.sahayak.auth.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The server owner's panel: see every account and today's usage, disable an
 * abusive account, hand out password-reset links (works even when the server
 * has no system mailbox).
 *
 * Who is admin: the account whose email equals APP_ADMIN_EMAIL — or, when
 * that is not set, the very first account created on this server (id 1).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    public record AdminUserView(Long id, String name, String email, String createdAt,
                                boolean disabled, long messagesToday, long pendingTasks,
                                String lastSeenAt) {
    }

    public record DisableRequest(boolean disabled) {
    }

    public record ResetLinkResponse(String link) {
    }

    private final UserRepository userRepository;
    private final AuthTokenRepository tokenRepository;
    private final AuthService authService;
    private final JdbcTemplate jdbc;
    private final AdminStatsService stats;
    private final String adminEmail;

    public AdminController(UserRepository userRepository,
                           AdminStatsService stats,
                           AuthTokenRepository tokenRepository,
                           AuthService authService,
                           JdbcTemplate jdbc,
                           @Value("${app.admin-email:}") String adminEmail) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.authService = authService;
        this.jdbc = jdbc;
        this.stats = stats;
        this.adminEmail = adminEmail;
    }

    /** Aggregate dashboard — counts only, never anyone's message content. */
    @GetMapping("/stats")
    public AdminStatsService.Dashboard stats(Authentication authentication) {
        requireAdmin(authentication);
        return stats.dashboard();
    }

    @GetMapping("/overview")
    public List<AdminUserView> overview(Authentication authentication) {
        requireAdmin(authentication);
        Map<Long, Long> messagesToday = countByUser("""
                SELECT c.user_id, COUNT(*) FROM spring_ai_chat_memory m
                JOIN conversations c
                  ON m.conversation_id = CONCAT('u', CAST(c.user_id AS text), ':c', CAST(c.id AS text))
                WHERE m.type = 'USER' AND m."timestamp" >= CURRENT_DATE
                GROUP BY c.user_id
                """);
        Map<Long, Long> pendingTasks = countByUser(
                "SELECT user_id, COUNT(*) FROM scheduled_tasks WHERE status = 'PENDING' GROUP BY user_id");

        return userRepository.findAll().stream()
                .map(u -> new AdminUserView(
                        u.getId(), u.getDisplayName(), u.getEmail(),
                        u.getCreatedAt() != null ? u.getCreatedAt().toString() : null,
                        u.isDisabled(),
                        messagesToday.getOrDefault(u.getId(), 0L),
                        pendingTasks.getOrDefault(u.getId(), 0L),
                        u.getLastSeenAt() != null ? u.getLastSeenAt().toString() : null))
                .toList();
    }

    @PostMapping("/users/{id}/disabled")
    public AdminUserView setDisabled(@PathVariable Long id, @RequestBody DisableRequest request,
                                     Authentication authentication) {
        var admin = requireAdmin(authentication);
        if (admin.id().equals(id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot disable your own account.");
        }
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such user."));
        user.setDisabled(request.disabled());
        userRepository.save(user);
        if (request.disabled()) {
            tokenRepository.deleteByUserId(id); // log them out everywhere immediately
        }
        return new AdminUserView(user.getId(), user.getDisplayName(), user.getEmail(),
                user.getCreatedAt() != null ? user.getCreatedAt().toString() : null,
                user.isDisabled(), 0, 0,
                user.getLastSeenAt() != null ? user.getLastSeenAt().toString() : null);
    }

    /** A one-time reset link the owner can hand to a locked-out user (no mailbox needed). */
    @PostMapping("/users/{id}/reset-link")
    public ResetLinkResponse resetLink(@PathVariable Long id, Authentication authentication) {
        requireAdmin(authentication);
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such user."));
        return new ResetLinkResponse(authService.createResetLink(user));
    }

    private AuthenticatedUser requireAdmin(Authentication authentication) {
        var user = AuthenticatedUser.from(authentication);
        boolean isAdmin = adminEmail != null && !adminEmail.isBlank()
                ? adminEmail.trim().equalsIgnoreCase(user.email())
                : user.id() == 1L;
        if (!isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the server owner can do that.");
        }
        return user;
    }

    private Map<Long, Long> countByUser(String sql) {
        Map<Long, Long> counts = new HashMap<>();
        try {
            jdbc.query(sql, rs -> {
                counts.put(rs.getLong(1), rs.getLong(2));
            });
        } catch (Exception e) {
            /* table may not exist yet on a fresh install — counts just stay 0 */
        }
        return counts;
    }
}
