package com.sahayak.usage;

import com.sahayak.agent.ProviderAccessService.ResolvedProvider;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UsageServiceTest {

    private final DailyUsageRepository repository = mock(DailyUsageRepository.class);

    private UsageService service(int cap) {
        return new UsageService(repository, cap, "owner@example.com");
    }

    private void alreadyUsed(int used) {
        DailyUsage row = new DailyUsage();
        row.setUsed(used);
        when(repository.findByUserIdAndDay(anyLong(), any())).thenReturn(Optional.of(row));
    }

    @Test
    void allowanceRunsOutAtTheCap() {
        UsageService service = service(5);
        alreadyUsed(4);
        assertTrue(service.hasRemaining(1L), "4 of 5 used — one left");

        alreadyUsed(5);
        assertFalse(service.hasRemaining(1L), "5 of 5 used — spent");
    }

    @Test
    void capOfZeroMeansNoLimitAtAll() {
        UsageService service = service(0);
        alreadyUsed(9999);
        assertFalse(service.enabled());
        assertTrue(service.hasRemaining(1L));

        service.record(1L);
        verify(repository, never()).increment(anyLong(), any());
    }

    @Test
    void theOwnerIsNeverLockedOutOfTheirOwnServer() {
        UsageService service = service(5);
        assertTrue(service.exempt("owner@example.com"));
        assertTrue(service.exempt("OWNER@Example.com"), "email match is case-insensitive");
        assertFalse(service.exempt("someone@example.com"));
    }

    @Test
    void aBlankAdminEmailExemptsNobody() {
        UsageService service = new UsageService(repository, 5, "");
        assertFalse(service.exempt(""));
        assertFalse(service.exempt("someone@example.com"));
    }

    @Test
    void recordingIncrementsInTheDatabaseAndOnlyInsertsWhenThereIsNoRow() {
        UsageService service = service(5);

        when(repository.increment(anyLong(), any())).thenReturn(1);
        service.record(7L);
        verify(repository, never()).saveAndFlush(any());

        when(repository.increment(anyLong(), any())).thenReturn(0);
        service.record(7L);
        verify(repository).saveAndFlush(any(DailyUsage.class));
    }

    @Test
    void remainingIsReportedForDisplay() {
        UsageService service = service(10);
        alreadyUsed(3);
        var allowance = service.allowanceOf(1L, "user@example.com", false);
        assertTrue(allowance.limited());
        assertEquals(10, allowance.cap());
        assertEquals(3, allowance.used());
        assertEquals(7, allowance.remaining());
    }

    @Test
    void ownKeyAndOwnerAreUnlimitedForDisplayToo() {
        UsageService service = service(10);
        alreadyUsed(10);
        assertFalse(service.allowanceOf(1L, "user@example.com", true).limited(), "own key = unlimited");
        assertFalse(service.allowanceOf(1L, "owner@example.com", false).limited(), "owner = unlimited");
    }

    /**
     * The rule the whole design rests on: only the server's shared keys are
     * metered. Free local answers and users on their own key must never count.
     */
    @Test
    void onlySharedServerKeysDrawOnThePool() {
        ResolvedProvider local = new ResolvedProvider("local", "Local", "qwen2.5:3b", null, "local",
                true, false, true);
        ResolvedProvider ownKey = new ResolvedProvider("gemini", "Gemini", "flash", null, "gemini:u4",
                true, true, false);
        ResolvedProvider serverKey = new ResolvedProvider("groq", "Groq", "gpt-oss-120b", null, "groq",
                true, false, false);
        ResolvedProvider quickLane = new ResolvedProvider("quick", "Quick", "llama-3.1-8b-instant", null,
                "groq:light", true, false, true);

        assertFalse(local.drawsOnServerPool(), "the local brain is free");
        assertFalse(ownKey.drawsOnServerPool(), "their own key is their own quota");
        assertTrue(serverKey.drawsOnServerPool(), "a shared server key is metered");
        assertTrue(quickLane.drawsOnServerPool(), "the quick lane still spends the server's Groq quota");
    }

    @Test
    void purgeDeletesOnlyOlderDays() {
        service(5).purgeOlderThan(3);
        verify(repository).deleteByDayBefore(any(LocalDate.class));
    }

    /** The nightly clean-up keeps a month of rows; nothing reads further back than today. */
    @Test
    void nightlyCleanUpKeepsThirtyDays() {
        service(5).purgeStaleRows();
        verify(repository).deleteByDayBefore(LocalDate.now().minusDays(30));
    }
}
