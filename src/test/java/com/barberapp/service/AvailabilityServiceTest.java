package com.barberapp.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.barberapp.model.Appointment;
import com.barberapp.model.Settings;

class AvailabilityServiceTest {

    // Tuesday 1 December 2026, 10:07. Default hours: Sun-Thu 09:00-19:00 with a 13:00-14:00 break,
    // Friday 08:00-14:00, Saturday closed, 15 minute steps, 21 day horizon.
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 7);
    private static final LocalDate NEXT_TUESDAY = LocalDate.of(2026, 12, 8);
    private final Settings settings = SettingsService.defaults();

    private static LocalTime t(String text) {
        return LocalTime.parse(text);
    }

    private static Appointment appointment(LocalDate date, String start, String end, String status) {
        return new Appointment("x", date, t(start), t(end), "דני", "0501234567", "תספורת", 30, 70, status, "tok", 0);
    }

    @Test
    void regularDayRespectsHoursAndBreak() {
        List<LocalTime> slots = AvailabilityService.compute(settings, NEXT_TUESDAY, 30, List.of(), NOW);

        assertThat(slots.getFirst()).isEqualTo(t("09:00"));
        assertThat(slots.getLast()).isEqualTo(t("18:30"));
        assertThat(slots).contains(t("12:30"), t("14:00"));
        assertThat(slots).doesNotContain(t("12:45"), t("13:00"), t("13:30"), t("13:45"), t("18:45"));
    }

    @Test
    void longerServiceEndsEarlierAndStopsBeforeTheBreak() {
        List<LocalTime> slots = AvailabilityService.compute(settings, NEXT_TUESDAY, 45, List.of(), NOW);

        assertThat(slots).contains(t("12:15"), t("18:15"));
        assertThat(slots).doesNotContain(t("12:30"), t("18:30"));
    }

    @Test
    void todayOffersOnlyTimesStillAhead() {
        List<LocalTime> slots = AvailabilityService.compute(settings, NOW.toLocalDate(), 30, List.of(), NOW);

        assertThat(slots.getFirst()).isEqualTo(t("10:15"));
    }

    @Test
    void takenTimeBlocksEveryOverlappingStart() {
        List<Appointment> taken = List.of(appointment(NEXT_TUESDAY, "10:00", "10:45", Appointment.BOOKED));

        List<LocalTime> slots = AvailabilityService.compute(settings, NEXT_TUESDAY, 30, taken, NOW);

        assertThat(slots).contains(t("09:30"), t("10:45"));
        assertThat(slots).doesNotContain(t("09:45"), t("10:00"), t("10:15"), t("10:30"));
    }

    @Test
    void cancelledAppointmentFreesItsTime() {
        List<Appointment> taken = List.of(appointment(NEXT_TUESDAY, "10:00", "10:45", Appointment.CANCELLED));

        assertThat(AvailabilityService.compute(settings, NEXT_TUESDAY, 30, taken, NOW)).contains(t("10:00"));
    }

    @Test
    void closedWeekdayAndClosedDateHaveNoTimes() {
        LocalDate saturday = LocalDate.of(2026, 12, 5);
        assertThat(AvailabilityService.compute(settings, saturday, 30, List.of(), NOW)).isEmpty();

        TreeSet<LocalDate> closed = new TreeSet<>(List.of(NEXT_TUESDAY));
        Settings withHoliday = new Settings(settings.weekly(), closed, settings.services(),
                settings.slotStepMinutes(), settings.bookingHorizonDays());
        assertThat(AvailabilityService.compute(withHoliday, NEXT_TUESDAY, 30, List.of(), NOW)).isEmpty();
    }

    @Test
    void pastDaysAndDaysBeyondTheHorizonHaveNoTimes() {
        assertThat(AvailabilityService.compute(settings, LocalDate.of(2026, 11, 30), 30, List.of(), NOW)).isEmpty();
        // horizon is 21 days: 1 December through 21 December
        assertThat(AvailabilityService.compute(settings, LocalDate.of(2026, 12, 21), 30, List.of(), NOW)).isNotEmpty();
        assertThat(AvailabilityService.compute(settings, LocalDate.of(2026, 12, 22), 30, List.of(), NOW)).isEmpty();
    }

    @Test
    void shortFridayEndsAtClosingTime() {
        List<LocalTime> slots = AvailabilityService.compute(settings, LocalDate.of(2026, 12, 4), 30, List.of(), NOW);

        assertThat(slots.getFirst()).isEqualTo(t("08:00"));
        assertThat(slots.getLast()).isEqualTo(t("13:30"));
    }
}
