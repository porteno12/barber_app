package com.barberapp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.barberapp.config.AppProperties;
import com.barberapp.model.Appointment;
import com.barberapp.notify.CustomerMessenger;
import com.barberapp.repository.InMemoryAppointmentRepository;
import com.barberapp.repository.InMemorySettingsRepository;
import com.barberapp.service.VerificationException.Reason;

class BookingVerificationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Jerusalem");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 8); // a Tuesday
    private static final LocalTime TEN = LocalTime.of(10, 0);

    /** A clock the test can move forward. */
    private static final class MovingClock extends Clock {
        private Instant now = LocalDateTime.of(2026, 12, 1, 10, 7).atZone(ZONE).toInstant();

        void forward(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZONE;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final MovingClock clock = new MovingClock();
    private final List<String> toBarber = new ArrayList<>();
    private final List<String> toCustomer = new ArrayList<>();
    private CustomerMessenger messenger = (phone, text) -> toCustomer.add(phone + " " + text);
    private InMemoryAppointmentRepository appointments;
    private AvailabilityService availability;
    private BookingVerification verification;

    @BeforeEach
    void setUp() {
        appointments = new InMemoryAppointmentRepository();
        SettingsService settings = new SettingsService(new InMemorySettingsRepository());
        SlotHolds holds = new SlotHolds(clock);
        availability = new AvailabilityService(settings, appointments, holds, clock);
        BookingService booking = new BookingService(appointments, settings, availability, toBarber::add, clock,
                Runnable::run);
        AppProperties props = new AppProperties("המספרה", "memory", ZONE, null, null, null);
        verification = new BookingVerification(booking, holds, (phone, text) -> messenger.send(phone, text), clock,
                props);
    }

    private String lastCode() {
        String text = toCustomer.getLast();
        return text.substring(text.length() - 6);
    }

    @Test
    void nothingIsBookedUntilTheCodeIsTyped() {
        BookingVerification.Pending p = verification.start("haircut", DAY, TEN, "דני", "050-1234567");

        assertThat(appointments.findByDate(DAY)).isEmpty();
        assertThat(toBarber).isEmpty();
        assertThat(toCustomer).singleElement().asString().startsWith("0501234567 קוד האישור לתור בהמספרה: ");
        assertThat(availability.freeSlots(DAY, 30)).doesNotContain(TEN, LocalTime.of(10, 15));

        Appointment a = verification.confirm(p.id(), lastCode());

        assertThat(a.customerName()).isEqualTo("דני");
        assertThat(appointments.findByDate(DAY)).hasSize(1);
        assertThat(toBarber).singleElement().asString().startsWith("תור חדש: דני");
        assertThat(verification.find(p.id())).isEmpty();
    }

    @Test
    void aHeldTimeIsRefusedToTheNextCustomer() {
        verification.start("haircut", DAY, TEN, "דני", "0501234567");

        BookingValidationException e = catchThrowableOfType(BookingValidationException.class,
                () -> verification.start("haircut", DAY, TEN, "יוסי", "0527654321"));

        assertThat(e.errors()).containsKey("time");
        assertThat(toCustomer).hasSize(1);
    }

    @Test
    void anUnconfirmedRequestRunsOutAndFreesTheTime() {
        BookingVerification.Pending p = verification.start("haircut", DAY, TEN, "דני", "0501234567");
        String code = lastCode();

        clock.forward(BookingVerification.TIME_TO_CONFIRM);

        assertThat(availability.freeSlots(DAY, 30)).contains(TEN);
        VerificationException e = catchThrowableOfType(VerificationException.class,
                () -> verification.confirm(p.id(), code));
        assertThat(e.reason()).isEqualTo(Reason.GONE);
        assertThat(appointments.findByDate(DAY)).isEmpty();
    }

    @Test
    void wrongCodesAreCountedAndThenTheRequestIsDropped() {
        BookingVerification.Pending p = verification.start("haircut", DAY, TEN, "דני", "0501234567");
        String wrong = lastCode().equals("000000") ? "111111" : "000000";

        for (int i = 1; i < BookingVerification.MAX_WRONG_CODES; i++) {
            VerificationException e = catchThrowableOfType(VerificationException.class,
                    () -> verification.confirm(p.id(), wrong));
            assertThat(e.reason()).isEqualTo(Reason.WRONG_CODE);
            assertThat(e.attemptsLeft()).isEqualTo(BookingVerification.MAX_WRONG_CODES - i);
        }
        VerificationException last = catchThrowableOfType(VerificationException.class,
                () -> verification.confirm(p.id(), wrong));

        assertThat(last.reason()).isEqualTo(Reason.GONE);
        assertThat(availability.freeSlots(DAY, 30)).contains(TEN);
        assertThat(appointments.findByDate(DAY)).isEmpty();
    }

    @Test
    void askingAgainFromTheSamePhoneReplacesTheEarlierRequest() {
        BookingVerification.Pending first = verification.start("haircut", DAY, TEN, "דני", "0501234567");
        BookingVerification.Pending second = verification.start("haircut", DAY, LocalTime.of(11, 0), "דני",
                "0501234567");

        assertThat(verification.find(first.id())).isEmpty();
        assertThat(availability.freeSlots(DAY, 30)).contains(TEN).doesNotContain(LocalTime.of(11, 0));
        assertThat(verification.confirm(second.id(), lastCode()).start()).isEqualTo(LocalTime.of(11, 0));
    }

    @Test
    void aNewCodeReplacesTheOldOneAndResendsAreLimited() {
        BookingVerification.Pending p = verification.start("haircut", DAY, TEN, "דני", "0501234567");

        VerificationException tooSoon = catchThrowableOfType(VerificationException.class,
                () -> verification.resend(p.id()));
        assertThat(tooSoon.reason()).isEqualTo(Reason.CANNOT_RESEND);

        clock.forward(BookingVerification.RESEND_WAIT);
        verification.resend(p.id());
        clock.forward(BookingVerification.RESEND_WAIT);
        verification.resend(p.id());
        assertThat(toCustomer).hasSize(BookingVerification.MAX_SENDS_PER_REQUEST);

        clock.forward(BookingVerification.RESEND_WAIT);
        assertThat(catchThrowableOfType(VerificationException.class, () -> verification.resend(p.id())).reason())
                .isEqualTo(Reason.CANNOT_RESEND);
        assertThat(verification.confirm(p.id(), lastCode())).isNotNull();
    }

    @Test
    void onePhoneCannotAskForCodesWithoutEnd() {
        for (int i = 0; i < BookingVerification.MAX_REQUESTS_PER_PHONE_PER_HOUR; i++) {
            verification.start("haircut", DAY, TEN, "דני", "0501234567");
        }

        BookingValidationException e = catchThrowableOfType(BookingValidationException.class,
                () -> verification.start("haircut", DAY, TEN, "דני", "0501234567"));

        assertThat(e.errors()).containsKey("phone");
        assertThat(toCustomer).hasSize(BookingVerification.MAX_REQUESTS_PER_PHONE_PER_HOUR);
    }

    @Test
    void aMessageThatCannotBeSentHoldsNothing() {
        messenger = (phone, text) -> {
            throw new IllegalStateException("Twilio is down");
        };

        BookingValidationException e = catchThrowableOfType(BookingValidationException.class,
                () -> verification.start("haircut", DAY, TEN, "דני", "0501234567"));

        assertThat(e.errors()).containsKey("phone");
        assertThat(availability.freeSlots(DAY, 30)).contains(TEN);
    }
}
