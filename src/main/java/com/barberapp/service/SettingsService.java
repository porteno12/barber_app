package com.barberapp.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.barberapp.model.DaySchedule;
import com.barberapp.model.ServiceOffering;
import com.barberapp.model.Settings;
import com.barberapp.repository.SettingsRepository;
import com.barberapp.repository.StorageException;

/** Reads and changes the barber's settings. Creates sensible defaults the first time the app runs. */
@Service
public class SettingsService {

    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);
    private static final long CACHE_NANOS = 30_000_000_000L;

    private final SettingsRepository repository;
    private Settings cached;
    private long cachedAt;

    public SettingsService(SettingsRepository repository) {
        this.repository = repository;
    }

    public synchronized Settings get() {
        if (cached == null || System.nanoTime() - cachedAt > CACHE_NANOS) {
            Settings loaded;
            try {
                loaded = repository.load().orElse(null);
            } catch (StorageException e) {
                if (cached == null) {
                    throw e;
                }
                log.warn("Could not refresh settings, using the last loaded ones: {}", e.getMessage());
                cachedAt = System.nanoTime();
                return cached;
            }
            if (loaded == null || loaded.services().isEmpty()) {
                loaded = loaded == null ? defaults() : withServices(loaded, defaults().services());
                repository.save(loaded);
            }
            remember(loaded);
        }
        return cached;
    }

    public void updateWeekly(Map<DayOfWeek, DaySchedule> weekly) {
        for (Map.Entry<DayOfWeek, DaySchedule> e : weekly.entrySet()) {
            validate(e.getKey(), e.getValue());
        }
        change(s -> new Settings(new EnumMap<>(weekly), s.closedDates(), s.services(),
                s.slotStepMinutes(), s.bookingHorizonDays()));
    }

    public void addClosedDate(LocalDate date) {
        change(s -> {
            TreeSet<LocalDate> dates = new TreeSet<>(s.closedDates());
            dates.add(date);
            return new Settings(s.weekly(), dates, s.services(), s.slotStepMinutes(), s.bookingHorizonDays());
        });
    }

    public void removeClosedDate(LocalDate date) {
        change(s -> {
            TreeSet<LocalDate> dates = new TreeSet<>(s.closedDates());
            dates.remove(date);
            return new Settings(s.weekly(), dates, s.services(), s.slotStepMinutes(), s.bookingHorizonDays());
        });
    }

    /** Adds a service when {@code id} is blank, otherwise updates the one with that id. */
    public void saveService(String id, String name, int durationMinutes, int price) {
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty() || cleanName.length() > 40) {
            throw new UserMessageException("שם השירות צריך להיות בין תו אחד ל-40 תווים.");
        }
        if (durationMinutes < 5 || durationMinutes > 480) {
            throw new UserMessageException("משך השירות צריך להיות בין 5 ל-480 דקות.");
        }
        if (price < 0 || price > 100_000) {
            throw new UserMessageException("המחיר צריך להיות מספר בין 0 ל-100,000.");
        }
        change(s -> {
            List<ServiceOffering> services = new ArrayList<>(s.services());
            if (id == null || id.isBlank()) {
                int order = services.stream().mapToInt(ServiceOffering::order).max().orElse(0) + 1;
                String newId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                services.add(new ServiceOffering(newId, cleanName, durationMinutes, price, order));
            } else {
                boolean found = false;
                for (int i = 0; i < services.size(); i++) {
                    ServiceOffering o = services.get(i);
                    if (o.id().equals(id)) {
                        services.set(i, new ServiceOffering(o.id(), cleanName, durationMinutes, price, o.order()));
                        found = true;
                    }
                }
                if (!found) {
                    throw new UserMessageException("השירות הזה כבר לא קיים.");
                }
            }
            return withServices(s, services);
        });
    }

    public void deleteService(String id) {
        change(s -> {
            List<ServiceOffering> services = new ArrayList<>(s.services());
            if (services.stream().noneMatch(o -> o.id().equals(id))) {
                return s;
            }
            if (services.size() == 1) {
                throw new UserMessageException("חייב להישאר לפחות שירות אחד.");
            }
            services.removeIf(o -> o.id().equals(id));
            return withServices(s, services);
        });
    }

    private synchronized void change(UnaryOperator<Settings> edit) {
        cached = null; // always edit the latest saved version
        Settings updated = edit.apply(get());
        repository.save(updated);
        remember(updated);
    }

    private void remember(Settings settings) {
        cached = settings;
        cachedAt = System.nanoTime();
    }

    private static Settings withServices(Settings s, List<ServiceOffering> services) {
        return new Settings(s.weekly(), s.closedDates(), List.copyOf(services),
                s.slotStepMinutes(), s.bookingHorizonDays());
    }

    private static void validate(DayOfWeek day, DaySchedule d) {
        if (!d.open()) {
            return;
        }
        String name = new com.barberapp.web.HebrewDates().dayName(day);
        if (!d.start().isBefore(d.end())) {
            throw new UserMessageException(name + ": שעת הסיום צריכה להיות אחרי שעת ההתחלה.");
        }
        if (d.hasBreak()) {
            if (!d.breakStart().isBefore(d.breakEnd())) {
                throw new UserMessageException(name + ": סוף ההפסקה צריך להיות אחרי תחילתה.");
            }
            if (d.breakStart().isBefore(d.start()) || d.breakEnd().isAfter(d.end())) {
                throw new UserMessageException(name + ": ההפסקה צריכה להיות בתוך שעות הפעילות.");
            }
        }
    }

    static Settings defaults() {
        Map<DayOfWeek, DaySchedule> weekly = new EnumMap<>(DayOfWeek.class);
        DaySchedule regular = new DaySchedule(true, LocalTime.of(9, 0), LocalTime.of(19, 0),
                LocalTime.of(13, 0), LocalTime.of(14, 0));
        for (DayOfWeek day : List.of(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY)) {
            weekly.put(day, regular);
        }
        weekly.put(DayOfWeek.FRIDAY, new DaySchedule(true, LocalTime.of(8, 0), LocalTime.of(14, 0), null, null));
        weekly.put(DayOfWeek.SATURDAY, DaySchedule.closed());

        List<ServiceOffering> services = List.of(
                new ServiceOffering("haircut", "תספורת", 30, 70, 1),
                new ServiceOffering("haircut-beard", "תספורת + זקן", 45, 100, 2));

        return new Settings(weekly, new TreeSet<>(), services, 15, 21);
    }
}
