package com.sahayak.auth;

import com.sahayak.common.SystemMailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The login limit as a visitor meets it: through the web address, with the headers our proxies add. */
class AuthControllerTest {

    private static final String OWNER = "owner@example.com";
    private static final String OWNERS_PHONE = "49.36.10.20";
    private static final String ATTACKER = "185.220.101.5";

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordResetTokenRepository resets = mock(PasswordResetTokenRepository.class);
    private final SystemMailService mail = mock(SystemMailService.class);
    private final AtomicInteger passwordsChecked = new AtomicInteger();

    /** Slow on purpose, like the real one, so that guesses sent together really overlap. */
    private final PasswordEncoder slowEncoder = new PasswordEncoder() {
        @Override
        public String encode(CharSequence raw) {
            return "hash of " + raw;
        }

        @Override
        public boolean matches(CharSequence raw, String hash) {
            passwordsChecked.incrementAndGet();
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return hash.equals("hash of " + raw);
        }
    };

    private final AuthService service = new AuthService(users, mock(AuthTokenRepository.class), resets, mail,
            slowEncoder, true, "http://localhost:5173");
    private final MockMvc web = MockMvcBuilders.standaloneSetup(new AuthController(service)).build();

    @BeforeEach
    void theOwnerHasAnAccount() {
        User owner = new User();
        owner.setId(1L);
        owner.setEmail(OWNER);
        owner.setPasswordHash("hash of right-password");
        when(users.findByEmailIgnoreCase(OWNER)).thenReturn(Optional.of(owner));
        when(users.findById(1L)).thenReturn(Optional.of(owner));
    }

    private int send(String path, String json, String visitor) throws Exception {
        return web.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json)
                        // what the backend sees: the visitor, then our own proxy's private address
                        .header("X-Forwarded-For", visitor + ", 172.20.0.1"))
                .andReturn().getResponse().getStatus();
    }

    private int login(String password, String visitor) throws Exception {
        return send("/api/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(OWNER, password), visitor);
    }

    /** Knowing someone's email must not be enough to lock them out. */
    @Test
    void someoneElsesWrongGuessesDoNotLockYouOut() throws Exception {
        for (int i = 0; i < 30; i++) {
            login("guess-" + i, ATTACKER);
        }

        assertEquals(429, login("another-guess", ATTACKER), "the attacker is stopped");
        assertEquals(200, login("right-password", OWNERS_PHONE), "the owner still gets in");
    }

    /** The first addresses in the header are whatever the visitor wrote there, so they must not count. */
    @Test
    void pretendingToComeFromManyAddressesDoesNotHelp() throws Exception {
        for (int i = 0; i < 10; i++) {
            login("guess-" + i, "10.1.1." + i + ", 8.8.8." + i + ", " + ATTACKER);
        }

        assertEquals(429, login("another-guess", "8.8.4.4, " + ATTACKER));
    }

    /** "Use Forgot password" is the advice we give, so it has to work. */
    @Test
    void resettingThePasswordUnlocksTheLogin() throws Exception {
        for (int i = 0; i < 11; i++) {
            login("forgotten-" + i, OWNERS_PHONE);
        }
        PasswordResetToken token = new PasswordResetToken();
        token.setUserId(1L);
        token.setExpiresAt(LocalDateTime.now().plusMinutes(30));
        when(resets.findByTokenHash(anyString())).thenReturn(Optional.of(token));

        assertEquals(200, send("/api/auth/reset", "{\"token\":\"t\",\"password\":\"brand-new-password\"}", OWNERS_PHONE));

        assertEquals(200, login("brand-new-password", OWNERS_PHONE));
    }

    /** Forty guesses at the same moment are still forty guesses. */
    @Test
    void guessesSentAllAtOnceStillHitTheLimit() throws Exception {
        try (var pool = Executors.newFixedThreadPool(40)) {
            CountDownLatch together = new CountDownLatch(1);
            List<Future<Integer>> answers = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                String guess = "guess-" + i;
                answers.add(pool.submit(() -> {
                    together.await();
                    return login(guess, ATTACKER);
                }));
            }
            together.countDown();
            for (Future<Integer> answer : answers) {
                answer.get();
            }
        }

        assertTrue(passwordsChecked.get() <= 10, passwordsChecked.get() + " passwords were checked, the limit is 10");
    }

    /** A stranger asking for reset emails must not use up the owner's own. */
    @Test
    void someoneElsesResetRequestsDoNotUseUpYours() throws Exception {
        when(mail.configured()).thenReturn(true);
        String json = "{\"email\":\"" + OWNER + "\"}";
        for (int i = 0; i < 20; i++) {
            send("/api/auth/forgot", json, ATTACKER);
        }
        verify(mail, atMost(3)).sendPasswordReset(eq(OWNER), any());
        reset(mail);
        when(mail.configured()).thenReturn(true);

        send("/api/auth/forgot", json, OWNERS_PHONE);

        verify(mail).sendPasswordReset(eq(OWNER), any());
    }
}
