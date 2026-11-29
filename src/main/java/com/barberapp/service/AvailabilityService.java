package com.barberapp.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.barberapp.model.Appointment;
import com.barberapp.model.DaySchedule;
import com.barberapp.model.Settings;
import com.barberapp.repository.AppointmentRepository;

/** Works out which days and start times a customer can book. */
@Service
public class AvailabilityService {

    /** One day in the customer's day picker. */
    public record DayOption(LocalDate date, boolean open, boolean today) {
    }

    private final SettingsService settings;
    private final AppointmentRepository appointments;
    private final SlotHolds holds;
    private final Clock clock;

    public AvailabilityService(SettingsService settings, AppointmentRepository appointments, Clock clock) {
        this(settings, appointments, new SlotHolds(clock), clock);
    }

    @Autowired
    public AvailabilityService(SettingsService settings, AppointmentRepository appointments, SlotHolds holds,
            Clock clock) {
        this.settings = settings;
        this.appointments = appointments;
        this.holds = holds;
        this.clock = clock;
    }

    /** The days a customer can choose from: today and the days after it, up to the booking horizon. */
    public List<DayOption> days() {
        Settings s = settings.get();
        LocalDate today = LocalDate.now(clock);
        List<DayOption> out = new ArrayList<>();
        for (int i = 0; i < s.bookingHorizonDays(); i++) {
            LocalDate date = today.plusDays(i);
            out.add(new DayOption(date, s.isOpenOn(date), i == 0));
        }
        return out;
    }

    public List<LocalTime> freeSlots(LocalDate date, int durationMinutes) {
        return freeSlots(date, durationMinutes, null);
    }

    /**
     * Free start times, counting times held for customers who are still confirming as taken.
     * The hold with the given id (may be null) is ignored, so its owner still sees the time as free.
     */
    public List<LocalTime> freeSlots(LocalDate date, int durationMinutes, String ownHoldId) {
        Settings s = settings.get();
        LocalDateTime now = LocalDateTime.now(clock);
        if (!bookable(s, date, now.toLocalDate())) {
            return List.of();
        }
        List<Appointment> taken = new ArrayList<>(appointments.findByDate(date));
        taken.addAll(holds.on(date, ownHoldId));
        return compute(s, date, durationMinutes, taken, now);
    }

    private static boolean bookable(Settings s, LocalDate date, LocalDate today) {
        return !date.isBefore(today) && date.isBefore(today.plusDays(s.bookingHorizonDays())) && s.isOpenOn(date);
    }

    /**
     * Free start times for an appointment of the given length: inside the day's hours, not across
     * the break, not overlapping an active appointment, and not in the past.
     */
    public static List<LocalTime> compute(Settings s, LocalDate date, int durationMinutes,
            List<Appointment> taken, LocalDateTime now) {
        List<LocalTime> out = new ArrayList<>();
        if (durationMinutes <= 0 || !bookable(s, date, now.toLocalDate())) {
            return out;
        }
        DaySchedule day = s.day(date.getDayOfWeek());
        int open = minutes(day.start());
        int close = minutes(day.end());
        int step = Math.max(5, s.slotStepMinutes());
        int nowMinutes = date.equals(now.toLocalDate()) ? minutes(now.toLocalTime()) : -1;

        for (int start = open; start + durationMinutes <= close; start += step) {
            int end = start + durationMinutes;
            if (start <= nowMinutes) {
                continue;
            }
            if (day.hasBreak() && start < minutes(day.breakEnd()) && end > minutes(day.breakStart())) {
                continue;
            }
            LocalTime from = LocalTime.of(start / 60, start % 60);
            LocalTime to = end >= 24 * 60 ? LocalTime.MAX : LocalTime.of(end / 60, end % 60);
            if (taken.stream().anyMatch(a -> a.overlaps(from, to))) {
                continue;
            }
            out.add(from);
        }
        return out;
    }

    private static int minutes(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }
}
