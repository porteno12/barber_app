package com.barberapp.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.barberapp.model.Appointment;

/**
 * Times kept aside for customers who asked for an appointment and have not yet typed their SMS
 * code. A hold hides its time from everyone else until it is released or runs out. Holds live in
 * memory only: after a restart the waiting customers simply start again.
 */
@Component
public class SlotHolds {

    private record Hold(Appointment slot, long expiresAt) {
    }

    private final Clock clock;
    private final Map<String, Hold> holds = new HashMap<>();

    public SlotHolds(Clock clock) {
        this.clock = clock;
    }

    /** Keeps the slot's time aside under the given id. Returns false when another hold already covers it. */
    public synchronized boolean tryHold(String id, Appointment slot, Duration ttl) {
        long now = clock.millis();
        holds.values().removeIf(h -> h.expiresAt() <= now);
        boolean taken = holds.entrySet().stream().anyMatch(e -> !e.getKey().equals(id)
                && e.getValue().slot().date().equals(slot.date())
                && e.getValue().slot().overlaps(slot.start(), slot.end()));
        if (taken) {
            return false;
        }
        holds.put(id, new Hold(slot, now + ttl.toMillis()));
        return true;
    }

    public synchronized void release(String id) {
        holds.remove(id);
    }

    /** The times held on one day, leaving out the hold with the given id (may be null). */
    public synchronized List<Appointment> on(LocalDate date, String exceptId) {
        long now = clock.millis();
        return holds.entrySet().stream()
                .filter(e -> e.getValue().expiresAt() > now && !e.getKey().equals(exceptId)
                        && e.getValue().slot().date().equals(date))
                .map(e -> e.getValue().slot())
                .toList();
    }
}
