package com.sahayak.usage;

import com.sahayak.auth.AuthenticatedUser;
import com.sahayak.keys.UserAiKeyService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What's left of today's shared-pool allowance — so the wall is never a surprise. */
@RestController
@RequestMapping("/api/usage")
public class UsageController {

    public record UsageView(boolean limited, int cap, int used, int remaining, boolean hasOwnKey) {
    }

    private final UsageService usage;
    private final UserAiKeyService userKeys;

    public UsageController(UsageService usage, UserAiKeyService userKeys) {
        this.usage = usage;
        this.userKeys = userKeys;
    }

    @GetMapping
    public UsageView mine(Authentication authentication) {
        var user = AuthenticatedUser.from(authentication);
        boolean hasOwnKey = !userKeys.providersOf(user.id()).isEmpty();
        if (!usage.enabled() || usage.exempt(user.email())) {
            return new UsageView(false, 0, 0, 0, hasOwnKey);
        }
        int used = usage.usedToday(user.id());
        return new UsageView(true, usage.cap(), used, Math.max(0, usage.cap() - used), hasOwnKey);
    }
}
