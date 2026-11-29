package com.barberapp.repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import com.barberapp.model.Appointment;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.MutableData;
import com.google.firebase.database.Transaction;

/** Appointments under /appointments/{yyyy-MM-dd}/{id} in Firebase Realtime Database. */
public class FirebaseAppointmentRepository implements AppointmentRepository {

    private final DatabaseReference root;

    public FirebaseAppointmentRepository(FirebaseDatabase database) {
        this.root = database.getReference("appointments");
    }

    @Override
    public List<Appointment> findByDate(LocalDate date) {
        return readDay(date, FirebaseSupport.read(root.child(date.toString())));
    }

    @Override
    public List<Appointment> findBetween(LocalDate from, LocalDate to) {
        List<Appointment> out = new ArrayList<>();
        if (from.isAfter(to)) {
            return out;
        }
        DataSnapshot snapshot = FirebaseSupport.read(
                root.orderByKey().startAt(from.toString()).endAt(to.toString()));
        for (DataSnapshot day : snapshot.getChildren()) {
            try {
                out.addAll(readDay(LocalDate.parse(day.getKey()), day));
            } catch (DateTimeParseException e) {
                // a key under /appointments that is not a date: skip it
            }
        }
        return out;
    }

    @Override
    public Optional<Appointment> find(LocalDate date, String id) {
        DataSnapshot snapshot = FirebaseSupport.read(root.child(date.toString()).child(id));
        return Optional.ofNullable(fromValue(date, id, snapshot.getValue()));
    }

    @Override
    public Optional<Appointment> createIfFree(Appointment draft) {
        DatabaseReference day = root.child(draft.date().toString());
        String id = day.push().getKey();
        CompletableFuture<Boolean> committed = new CompletableFuture<>();

        // The transaction re-runs on the server's latest data, so two customers booking the
        // same time at once cannot both succeed.
        day.runTransaction(new Transaction.Handler() {
            @Override
            public Transaction.Result doTransaction(MutableData current) {
                for (MutableData child : current.getChildren()) {
                    Appointment existing = fromValue(draft.date(), child.getKey(), child.getValue());
                    if (existing != null && existing.overlaps(draft.start(), draft.end())) {
                        return Transaction.abort();
                    }
                }
                current.child(id).setValue(toMap(draft));
                return Transaction.success(current);
            }

            @Override
            public void onComplete(DatabaseError error, boolean wasCommitted, DataSnapshot snapshot) {
                if (error != null) {
                    committed.completeExceptionally(error.toException());
                } else {
                    committed.complete(wasCommitted);
                }
            }
        });

        return FirebaseSupport.await(committed) ? Optional.of(draft.withId(id)) : Optional.empty();
    }

    @Override
    public void cancel(LocalDate date, String id) {
        FirebaseSupport.await(root.child(date.toString()).child(id).child("status")
                .setValueAsync(Appointment.CANCELLED));
    }

    private static List<Appointment> readDay(LocalDate date, DataSnapshot day) {
        List<Appointment> out = new ArrayList<>();
        for (DataSnapshot child : day.getChildren()) {
            Appointment a = fromValue(date, child.getKey(), child.getValue());
            if (a != null) {
                out.add(a);
            }
        }
        return out;
    }

    static Map<String, Object> toMap(Appointment a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("customerName", a.customerName());
        m.put("phone", a.phone());
        m.put("serviceName", a.serviceName());
        m.put("durationMinutes", a.durationMinutes());
        m.put("price", a.price());
        m.put("start", a.start().toString());
        m.put("end", a.end().toString());
        m.put("status", a.status());
        m.put("cancelToken", a.cancelToken());
        m.put("createdAt", a.createdAt());
        return m;
    }

    /** Returns null for missing or malformed records, so one bad row never breaks a whole day. */
    static Appointment fromValue(LocalDate date, String id, Object value) {
        if (!(value instanceof Map<?, ?> m)) {
            return null;
        }
        try {
            return new Appointment(
                    id,
                    date,
                    LocalTime.parse(String.valueOf(m.get("start"))),
                    LocalTime.parse(String.valueOf(m.get("end"))),
                    text(m.get("customerName")),
                    text(m.get("phone")),
                    text(m.get("serviceName")),
                    number(m.get("durationMinutes")),
                    number(m.get("price")),
                    m.get("status") == null ? Appointment.BOOKED : text(m.get("status")),
                    text(m.get("cancelToken")),
                    m.get("createdAt") instanceof Number n ? n.longValue() : 0L);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String text(Object o) {
        return o == null ? "" : o.toString();
    }

    private static int number(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }
}
