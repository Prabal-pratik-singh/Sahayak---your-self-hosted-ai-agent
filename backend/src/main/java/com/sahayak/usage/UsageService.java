package com.sahayak.usage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The daily allowance on the server's SHARED AI keys.
 *
 * The shared pool is three companies' free tiers, and its real ceiling is
 * brutally small — a few thousand tokens per minute across the whole site — so
 * without a per-user allowance two enthusiastic people can make Sahayak look
 * broken for everyone else by lunchtime.
 *
 * Deliberately, this counts ONLY messages that spend the shared pool:
 * <ul>
 *   <li>the local brain is free and unmetered — chatter never costs anyone an allowance</li>
 *   <li>a user on their own key is never counted; that is the whole point of BYOK,
 *       and the allowance exists to make bringing a key worth it</li>
 * </ul>
 */
@Service
public class UsageService {

    private static final Logger log = LoggerFactory.getLogger(UsageService.class);

    /** What a user has left today, and whether they are subject to a limit at all. */
    public record Allowance(boolean limited, int cap, int used, int remaining, String resetsAt) {
        public static Allowance unlimited() {
            return new Allowance(false, 0, 0, Integer.MAX_VALUE, "");
        }
    }

    private final DailyUsageRepository repository;
    private final int dailyCap;
    private final ZoneId zone;
    private final String adminEmail;

    public UsageService(DailyUsageRepository repository,
                        @Value("${app.daily-message-cap:40}") int dailyCap,
                        @Value("${app.admin-email:}") String adminEmail) {
        this.repository = repository;
        this.dailyCap = dailyCap;
        this.adminEmail = adminEmail;
        this.zone = ZoneId.systemDefault();
    }

    /** Set app.daily-message-cap to 0 (or less) to turn the allowance off entirely. */
    public boolean enabled() {
        return dailyCap > 0;
    }

    public int cap() {
        return dailyCap;
    }

    /** The owner can't be locked out of their own server while testing it. */
    public boolean exempt(String email) {
        return adminEmail != null && !adminEmail.isBlank() && adminEmail.trim().equalsIgnoreCase(email);
    }

    public Allowance allowanceOf(Long userId, String email, boolean hasOwnKey) {
        if (!enabled() || exempt(email) || hasOwnKey) {
            return Allowance.unlimited();
        }
        int used = usedToday(userId);
        return new Allowance(true, dailyCap, used, Math.max(0, dailyCap - used), "midnight");
    }

    public int usedToday(Long userId) {
        return repository.findByUserIdAndDay(userId, today()).map(DailyUsage::getUsed).orElse(0);
    }

    /** True when this user still has shared-pool messages left today. */
    public boolean hasRemaining(Long userId) {
        return !enabled() || usedToday(userId) < dailyCap;
    }

    /**
     * Records one shared-pool message. Upsert without a race: try to increment an
     * existing row, and only insert when there wasn't one — if another request
     * inserted it first, the unique constraint sends us back to incrementing.
     */
    @Transactional
    public void record(Long userId) {
        if (!enabled()) {
            return;
        }
        LocalDate day = today();
        if (repository.increment(userId, day) > 0) {
            return;
        }
        try {
            DailyUsage fresh = new DailyUsage();
            fresh.setUserId(userId);
            fresh.setDay(day);
            fresh.setUsed(1);
            repository.saveAndFlush(fresh);
        } catch (DataIntegrityViolationException raced) {
            repository.increment(userId, day);
        }
    }

    /**
     * The message a user sees when the allowance runs out — honest, and a way
     * forward that fits their situation. Telling someone who already brought a
     * key to "add your own key" is useless advice they have already taken.
     */
    public String wallMessage(boolean hasOwnKey) {
        if (hasOwnKey) {
            return "Your own AI key can't answer right now (it may be out of quota), and you've also used your "
                    + dailyCap + " shared messages for today (those reset at midnight). Your key will "
                    + "recover on your provider's own schedule — usually within a day. You can also add "
                    + "a key for a second engine in Settings → AI engine keys, so one running dry "
                    + "doesn't stop you.";
        }
        return "You've used your " + dailyCap + " free messages for today on Sahayak's shared AI — "
                + "they reset at midnight. To keep going right now with no limit, add your own free "
                + "AI key in Settings → AI engine keys. It takes about two minutes, costs nothing, "
                + "and runs on your own quota instead of the shared one.";
    }

    /**
     * Nightly at 03:30: without this the table grows by one row per active
     * user per day, forever. @Transactional sits here too because the
     * scheduler calls this method through the proxy, while the call below
     * stays inside this class and would skip purgeOlderThan's own annotation.
     */
    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void purgeStaleRows() {
        purgeOlderThan(30);
    }

    /** Old rows are dead weight; nothing reads yesterday. */
    @Transactional
    public void purgeOlderThan(int days) {
        repository.deleteByDayBefore(today().minusDays(days));
        log.debug("Purged daily-usage rows older than {} days", days);
    }

    private LocalDate today() {
        return LocalDate.now(zone);
    }
}
