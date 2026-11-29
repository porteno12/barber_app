package com.barberapp.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.barberapp.model.Appointment;

public interface AppointmentRepository {

    /** All appointments of one day, cancelled ones included, in no particular order. */
    List<Appointment> findByDate(LocalDate date);

    /** All appointments from {@code from} to {@code to}, both inclusive. */
    List<Appointment> findBetween(LocalDate from, LocalDate to);

    Optional<Appointment> find(LocalDate date, String id);

    /**
     * Stores the appointment only if its time does not overlap an active appointment on the same
     * day. The check and the write are atomic. Returns the stored appointment with its id, or
     * empty when the time is already taken.
     */
    Optional<Appointment> createIfFree(Appointment draft);

    void cancel(LocalDate date, String id);
}
