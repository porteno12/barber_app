package com.barberapp.repository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import com.barberapp.model.Appointment;

/** Keeps appointments in memory. Used until Firebase is configured, and in tests. */
public class InMemoryAppointmentRepository implements AppointmentRepository {

    private final TreeMap<LocalDate, Map<String, Appointment>> days = new TreeMap<>();

    @Override
    public synchronized List<Appointment> findByDate(LocalDate date) {
        return new ArrayList<>(days.getOrDefault(date, Map.of()).values());
    }

    @Override
    public synchronized List<Appointment> findBetween(LocalDate from, LocalDate to) {
        List<Appointment> out = new ArrayList<>();
        if (from.isAfter(to)) {
            return out;
        }
        days.subMap(from, true, to, true).values().forEach(day -> out.addAll(day.values()));
        return out;
    }

    @Override
    public synchronized Optional<Appointment> find(LocalDate date, String id) {
        return Optional.ofNullable(days.getOrDefault(date, Map.of()).get(id));
    }

    @Override
    public synchronized Optional<Appointment> createIfFree(Appointment draft) {
        Map<String, Appointment> day = days.computeIfAbsent(draft.date(), d -> new LinkedHashMap<>());
        boolean taken = day.values().stream().anyMatch(a -> a.overlaps(draft.start(), draft.end()));
        if (taken) {
            return Optional.empty();
        }
        Appointment saved = draft.withId(UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        day.put(saved.id(), saved);
        return Optional.of(saved);
    }

    @Override
    public synchronized void cancel(LocalDate date, String id) {
        Map<String, Appointment> day = days.get(date);
        if (day != null) {
            day.computeIfPresent(id, (k, a) -> a.withStatus(Appointment.CANCELLED));
        }
    }
}
