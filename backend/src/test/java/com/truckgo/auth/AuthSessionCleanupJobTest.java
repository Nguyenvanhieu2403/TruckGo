package com.truckgo.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthSessionCleanupJobTest {
    private final Instant now = Instant.parse("2026-11-17T00:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final AuthSessionCleaner cleaner = mock(AuthSessionCleaner.class);

    @Test void deletesInBatchesUntilABatchIsNotFull() {
        Instant cutoff = now.minus(Duration.ofDays(30));
        when(cleaner.deleteBatch(cutoff, 2)).thenReturn(2, 2, 1);
        AuthSessionCleanupJob job = new AuthSessionCleanupJob(cleaner, clock, Duration.ofDays(30), 2);

        assertThat(job.cleanup()).isEqualTo(5);
        verify(cleaner, times(3)).deleteBatch(cutoff, 2);
    }

    @Test void stopsQuietlyWhenTheDatabaseFails() {
        when(cleaner.deleteBatch(any(), eq(10))).thenReturn(10).thenThrow(new IllegalStateException("db down"));
        AuthSessionCleanupJob job = new AuthSessionCleanupJob(cleaner, clock, Duration.ofDays(1), 10);

        assertThat(job.cleanup()).isEqualTo(10);
        verify(cleaner, times(2)).deleteBatch(any(), eq(10));
    }

    @Test void boundsTheWorkOfOneRun() {
        when(cleaner.deleteBatch(any(), eq(1))).thenReturn(1);
        AuthSessionCleanupJob job = new AuthSessionCleanupJob(cleaner, clock, Duration.ZERO, 1);

        assertThat(job.cleanup()).isEqualTo(50);
    }

    @Test void rejectsInvalidSettings() {
        assertThatThrownBy(() -> new AuthSessionCleanupJob(cleaner, clock, Duration.ofDays(-1), 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuthSessionCleanupJob(cleaner, clock, Duration.ofDays(1), 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
