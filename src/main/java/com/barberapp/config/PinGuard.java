package com.barberapp.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Component;

/** Checks the barber PIN and locks further tries for a while after repeated wrong ones. */
@Component
public class PinGuard {

    static final int MAX_FAILURES = 5;
    /** Each lock in a row is longer than the last: 5 minutes, 15 minutes, then an hour. */
    static final List<Duration> LOCKS = List.of(Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofHours(1));

    private final byte[] pin;
    private final Clock clock;
    private int failures;
    private int locksInARow;
    private Instant lockedUntil = Instant.MIN;

    public PinGuard(AppProperties props, Clock clock) {
        String configured = props.barber().pin() == null ? "" : props.barber().pin().trim();
        if (configured.length() < 4) {
            throw new IllegalStateException("The barber PIN (app.barber.pin / BARBER_PIN) must be at least 4 characters");
        }
        this.pin = configured.getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
    }

    /** Seconds until tries are allowed again, 0 when not locked. */
    public synchronized long lockedSeconds() {
        long left = Duration.between(clock.instant(), lockedUntil).toSeconds();
        return Math.max(0, left);
    }

    public synchronized boolean check(String candidate) {
        if (lockedSeconds() > 0 || candidate == null) {
            return false;
        }
        // MessageDigest.isEqual compares in constant time
        if (MessageDigest.isEqual(pin, candidate.getBytes(StandardCharsets.UTF_8))) {
            failures = 0;
            locksInARow = 0;
            return true;
        }
        if (++failures >= MAX_FAILURES) {
            failures = 0;
            lockedUntil = clock.instant().plus(LOCKS.get(Math.min(locksInARow, LOCKS.size() - 1)));
            locksInARow++;
        }
        return false;
    }
}
