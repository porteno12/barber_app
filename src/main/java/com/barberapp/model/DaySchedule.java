package com.barberapp.model;

import java.time.LocalTime;

/** Working hours of one weekday. The break is optional: both break fields are null when there is none. */
public record DaySchedule(boolean open, LocalTime start, LocalTime end, LocalTime breakStart, LocalTime breakEnd) {

    public boolean hasBreak() {
        return breakStart != null && breakEnd != null;
    }

    public static DaySchedule closed() {
        return new DaySchedule(false, LocalTime.of(9, 0), LocalTime.of(19, 0), null, null);
    }
}
