package com.barberapp.model;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * One booked appointment. The service name, length and price are copied at booking time so later
 * edits to the service list do not change existing appointments.
 */
public record Appointment(
        String id,
        LocalDate date,
        LocalTime start,
        LocalTime end,
        String customerName,
        String phone,
        String serviceName,
        int durationMinutes,
        int price,
        String status,
        String cancelToken,
        long createdAt) {

    public static final String BOOKED = "booked";
    public static final String CANCELLED = "cancelled";

    public boolean active() {
        return !CANCELLED.equals(status);
    }

    /** True when this appointment still holds its time and that time intersects [from, to). */
    public boolean overlaps(LocalTime from, LocalTime to) {
        return active() && from.isBefore(end) && to.isAfter(start);
    }

    public Appointment withId(String newId) {
        return new Appointment(newId, date, start, end, customerName, phone, serviceName,
                durationMinutes, price, status, cancelToken, createdAt);
    }

    public Appointment withStatus(String newStatus) {
        return new Appointment(id, date, start, end, customerName, phone, serviceName,
                durationMinutes, price, newStatus, cancelToken, createdAt);
    }
}
