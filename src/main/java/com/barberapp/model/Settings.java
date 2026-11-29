package com.barberapp.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;

/** Everything the barber can edit: weekly hours, single closed dates and the service list. */
public record Settings(
        Map<DayOfWeek, DaySchedule> weekly,
        SortedSet<LocalDate> closedDates,
        List<ServiceOffering> services,
        int slotStepMinutes,
        int bookingHorizonDays) {

    public DaySchedule day(DayOfWeek day) {
        return weekly.getOrDefault(day, DaySchedule.closed());
    }

    public boolean isOpenOn(LocalDate date) {
        return day(date.getDayOfWeek()).open() && !closedDates.contains(date);
    }

    public Optional<ServiceOffering> service(String id) {
        return services.stream().filter(s -> s.id().equals(id)).findFirst();
    }
}
