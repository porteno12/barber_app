package com.barberapp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.barberapp.model.Appointment;
import com.barberapp.notify.BarberNotifier;
import com.barberapp.repository.InMemoryAppointmentRepository;
import com.barberapp.repository.InMemorySettingsRepository;

class BookingServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Jerusalem");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 8); // a Tuesday
    private static final LocalTime TEN = LocalTime.of(10, 0);

    private final List<String> sent = new ArrayList<>();
    private BarberNotifier notifier = sent::add;
    private InMemoryAppointmentRepository appointments;
    private SettingsService settings;
    private BookingService booking;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(LocalDateTime.of(2026, 12, 1, 10, 7).atZone(ZONE).toInstant(), ZONE);
        appointments = new InMemoryAppointmentRepository();
        settings = new SettingsService(new InMemorySettingsRepository());
        AvailabilityService availability = new AvailabilityService(settings, appointments, clock);
        // Runnable::run sends the notification on the calling thread, so the test can assert on it.
        booking = new BookingService(appointments, settings, availability, text -> notifier.send(text), clock,
                Runnable::run);
    }

    @Test
    void bookingSavesACopyOfTheServiceAndTellsTheBarber() {
        Appointment a = booking.book("haircut-beard", DAY, TEN, "  דני   כהן ", "050-123 4567");

        assertThat(a.id()).isNotBlank();
        assertThat(a.customerName()).isEqualTo("דני כהן");
        assertThat(a.phone()).isEqualTo("0501234567");
        assertThat(a.serviceName()).isEqualTo("תספורת + זקן");
        assertThat(a.end()).isEqualTo(LocalTime.of(10, 45));
        assertThat(a.price()).isEqualTo(100);
        assertThat(appointments.findByDate(DAY)).hasSize(1);
        assertThat(sent).singleElement().asString()
                .startsWith("תור חדש: דני כהן, תספורת + זקן, יום שלישי 8.12 בשעה 10:00, טלפון 050-1234567");
    }

    @Test
    void sameOrOverlappingTimeIsRefused() {
        booking.book("haircut", DAY, TEN, "דני", "0501234567");

        BookingValidationException same = catchThrowableOfType(BookingValidationException.class,
                () -> booking.book("haircut", DAY, TEN, "יוסי", "0527654321"));
        BookingValidationException overlapping = catchThrowableOfType(BookingValidationException.class,
                () -> booking.book("haircut", DAY, LocalTime.of(10, 15), "יוסי", "0527654321"));

        assertThat(same.errors()).containsKey("time");
        assertThat(overlapping.errors()).containsKey("time");
        assertThat(appointments.findByDate(DAY)).hasSize(1);
        assertThat(sent).hasSize(1);
    }

    @Test
    void badDetailsAreReportedPerField() {
        BookingValidationException e = catchThrowableOfType(BookingValidationException.class,
                () -> booking.book("no-such-service", null, null, "א", "12345"));

        assertThat(e.errors()).containsOnlyKeys("service", "date", "time", "name", "phone");
        assertThat(sent).isEmpty();
    }

    @Test
    void closedDayPastTimeAndOffGridTimeAreRefused() {
        LocalDate saturday = LocalDate.of(2026, 12, 5);
        assertThatThrownBy(() -> booking.book("haircut", saturday, TEN, "דני", "0501234567"))
                .isInstanceOf(BookingValidationException.class);
        assertThatThrownBy(() -> booking.book("haircut", LocalDate.of(2026, 12, 1), LocalTime.of(9, 0), "דני",
                "0501234567")).isInstanceOf(BookingValidationException.class);
        assertThatThrownBy(() -> booking.book("haircut", DAY, LocalTime.of(10, 7), "דני", "0501234567"))
                .isInstanceOf(BookingValidationException.class);
    }

    @Test
    void customerCancelsOnlyWithTheRightToken() {
        Appointment a = booking.book("haircut", DAY, TEN, "דני", "0501234567");

        assertThat(booking.cancelByCustomer(DAY, a.id(), "wrong-token")).isFalse();
        assertThat(appointments.find(DAY, a.id()).orElseThrow().active()).isTrue();

        assertThat(booking.cancelByCustomer(DAY, a.id(), a.cancelToken())).isTrue();
        assertThat(appointments.find(DAY, a.id()).orElseThrow().active()).isFalse();
        assertThat(sent).hasSize(2);
        assertThat(sent.get(1)).startsWith("תור בוטל על ידי הלקוח: דני");

        // the time is free again, and cancelling twice does not notify twice
        assertThat(booking.cancelByCustomer(DAY, a.id(), a.cancelToken())).isTrue();
        assertThat(sent).hasSize(2);
        booking.book("haircut", DAY, TEN, "יוסי", "0527654321");
    }

    @Test
    void failingNotificationDoesNotFailTheBooking() {
        notifier = text -> {
            throw new IllegalStateException("Twilio is down");
        };

        Appointment a = booking.book("haircut", DAY, TEN, "דני", "0501234567");

        assertThat(appointments.find(DAY, a.id())).isPresent();
    }

    @Test
    void editingAServiceLaterDoesNotChangeABookedAppointment() {
        Appointment a = booking.book("haircut", DAY, TEN, "דני", "0501234567");

        settings.saveService("haircut", "תספורת קצרה", 20, 60);
        settings.deleteService("haircut-beard");

        Appointment stored = appointments.find(DAY, a.id()).orElseThrow();
        assertThat(stored.serviceName()).isEqualTo("תספורת");
        assertThat(stored.durationMinutes()).isEqualTo(30);
        assertThat(stored.price()).isEqualTo(70);
        assertThatThrownBy(() -> settings.deleteService("haircut")).isInstanceOf(UserMessageException.class);
    }

    @Test
    void onlyOneOfManySimultaneousBookingsForTheSameTimeWins() throws Exception {
        int customers = 24;
        AtomicInteger won = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(customers)) {
            for (int i = 0; i < customers; i++) {
                pool.submit(() -> {
                    start.await();
                    try {
                        booking.book("haircut", DAY, TEN, "לקוח", "0501234567");
                        won.incrementAndGet();
                    } catch (BookingValidationException expected) {
                        // lost the race
                    }
                    return null;
                });
            }
            start.countDown();
        }

        assertThat(won).hasValue(1);
        assertThat(appointments.findByDate(DAY)).hasSize(1);
    }
}
