package com.barberapp.repository;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

import com.barberapp.model.DaySchedule;
import com.barberapp.model.ServiceOffering;
import com.barberapp.model.Settings;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

/** The barber's settings under /settings in Firebase Realtime Database. */
public class FirebaseSettingsRepository implements SettingsRepository {

    private final DatabaseReference ref;

    public FirebaseSettingsRepository(FirebaseDatabase database) {
        this.ref = database.getReference("settings");
    }

    @Override
    public Optional<Settings> load() {
        DataSnapshot snapshot = FirebaseSupport.read(ref);
        return snapshot.getValue() instanceof Map<?, ?> m ? Optional.of(fromMap(m)) : Optional.empty();
    }

    @Override
    public void save(Settings settings) {
        FirebaseSupport.await(ref.setValueAsync(toMap(settings)));
    }

    static Map<String, Object> toMap(Settings s) {
        Map<String, Object> weekly = new LinkedHashMap<>();
        s.weekly().forEach((day, d) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("open", d.open());
            m.put("start", d.start().toString());
            m.put("end", d.end().toString());
            if (d.hasBreak()) {
                m.put("breakStart", d.breakStart().toString());
                m.put("breakEnd", d.breakEnd().toString());
            }
            weekly.put(day.name(), m);
        });

        Map<String, Object> closed = new LinkedHashMap<>();
        s.closedDates().forEach(date -> closed.put(date.toString(), true));

        Map<String, Object> services = new LinkedHashMap<>();
        for (ServiceOffering o : s.services()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", o.name());
            m.put("durationMinutes", o.durationMinutes());
            m.put("price", o.price());
            m.put("order", o.order());
            services.put(o.id(), m);
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("weekly", weekly);
        root.put("closedDates", closed);
        root.put("services", services);
        root.put("slotStepMinutes", s.slotStepMinutes());
        root.put("bookingHorizonDays", s.bookingHorizonDays());
        return root;
    }

    static Settings fromMap(Map<?, ?> root) {
        Map<DayOfWeek, DaySchedule> weekly = new EnumMap<>(DayOfWeek.class);
        if (root.get("weekly") instanceof Map<?, ?> w) {
            for (DayOfWeek day : DayOfWeek.values()) {
                if (w.get(day.name()) instanceof Map<?, ?> m) {
                    weekly.put(day, new DaySchedule(
                            Boolean.TRUE.equals(m.get("open")),
                            time(m.get("start"), LocalTime.of(9, 0)),
                            time(m.get("end"), LocalTime.of(19, 0)),
                            time(m.get("breakStart"), null),
                            time(m.get("breakEnd"), null)));
                }
            }
        }
        for (DayOfWeek day : DayOfWeek.values()) {
            weekly.putIfAbsent(day, DaySchedule.closed());
        }

        TreeSet<LocalDate> closed = new TreeSet<>();
        if (root.get("closedDates") instanceof Map<?, ?> c) {
            for (Object key : c.keySet()) {
                try {
                    closed.add(LocalDate.parse(key.toString()));
                } catch (RuntimeException ignored) {
                    // skip a malformed date key
                }
            }
        }

        List<ServiceOffering> services = new ArrayList<>();
        if (root.get("services") instanceof Map<?, ?> sv) {
            sv.forEach((id, value) -> {
                if (value instanceof Map<?, ?> m) {
                    services.add(new ServiceOffering(
                            id.toString(),
                            m.get("name") == null ? "" : m.get("name").toString(),
                            number(m.get("durationMinutes"), 30),
                            number(m.get("price"), 0),
                            number(m.get("order"), 0)));
                }
            });
        }
        services.sort(Comparator.comparingInt(ServiceOffering::order));

        return new Settings(weekly, closed, services,
                number(root.get("slotStepMinutes"), 15),
                number(root.get("bookingHorizonDays"), 21));
    }

    private static LocalTime time(Object o, LocalTime fallback) {
        try {
            return o == null ? fallback : LocalTime.parse(o.toString());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static int number(Object o, int fallback) {
        return o instanceof Number n ? n.intValue() : fallback;
    }
}
