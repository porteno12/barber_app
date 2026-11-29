package com.barberapp.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.barberapp.model.Appointment;
import com.barberapp.model.ServiceOffering;
import com.barberapp.notify.BarberNotifier;
import com.barberapp.repository.AppointmentRepository;
import com.barberapp.web.HebrewDates;

/** Creates and cancels appointments, and tells the barber about both. */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    private static final String ID_PATTERN = "[A-Za-z0-9_-]{1,40}";

    private final AppointmentRepository appointments;
    private final SettingsService settings;
    private final AvailabilityService availability;
    private final BarberNotifier notifier;
    private final Clock clock;
    private final Executor notifyExecutor;
    private final HebrewDates he = new HebrewDates();
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public BookingService(AppointmentRepository appointments, SettingsService settings,
            AvailabilityService availability, BarberNotifier notifier, Clock clock) {
        this(appointments, settings, availability, notifier, clock, Executors.newVirtualThreadPerTaskExecutor());
    }

    BookingService(AppointmentRepository appointments, SettingsService settings,
            AvailabilityService availability, BarberNotifier notifier, Clock clock, Executor notifyExecutor) {
        this.appointments = appointments;
        this.settings = settings;
        this.availability = availability;
        this.notifier = notifier;
        this.clock = clock;
        this.notifyExecutor = notifyExecutor;
    }

    /** What a customer asked for, after it was checked and tidied. */
    public record Request(ServiceOffering service, LocalDate date, LocalTime time, String name, String phone) {

        /** The time this request would occupy, in the shape the availability check understands. */
        public Appointment slot() {
            return new Appointment(null, date, time, time.plusMinutes(service.durationMinutes()), name, phone,
                    service.name(), service.durationMinutes(), service.price(), Appointment.BOOKED, "", 0);
        }
    }

    /**
     * Checks what the customer entered and that the time is free, without booking anything. Throws
     * {@link BookingValidationException} otherwise. The hold with the given id (may be null) does
     * not count as taking the time.
     */
    public Request check(String serviceId, LocalDate date, LocalTime time, String name, String phone,
            String ownHoldId) {
        Map<String, String> errors = new LinkedHashMap<>();

        ServiceOffering service = serviceId == null ? null : settings.get().service(serviceId).orElse(null);
        if (service == null) {
            errors.put("service", "בחרו שירות.");
        }
        if (date == null) {
            errors.put("date", "בחרו יום.");
        }
        if (time == null) {
            errors.put("time", "בחרו שעה.");
        }
        String cleanName = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (cleanName.length() < 2 || cleanName.length() > 40) {
            errors.put("name", "כתבו שם באורך 2 עד 40 תווים.");
        }
        String cleanPhone = normalizePhone(phone);
        if (cleanPhone == null) {
            errors.put("phone", "כתבו מספר נייד ישראלי, למשל 050-1234567.");
        }
        if (!errors.isEmpty()) {
            throw new BookingValidationException(errors);
        }

        // Covers closed days, the break, past times, the booking horizon, taken times and held times.
        if (!availability.freeSlots(date, service.durationMinutes(), ownHoldId).contains(time)) {
            throw new BookingValidationException(Map.of("time", "השעה הזאת כבר לא פנויה. בחרו שעה אחרת."));
        }
        return new Request(service, date, time, cleanName, cleanPhone);
    }

    /**
     * Books an appointment. Throws {@link BookingValidationException} when something the customer
     * entered is wrong or the time is no longer free.
     */
    public Appointment book(String serviceId, LocalDate date, LocalTime time, String name, String phone) {
        return book(serviceId, date, time, name, phone, null);
    }

    /** Books an appointment for the customer who owns the hold with the given id (may be null). */
    public Appointment book(String serviceId, LocalDate date, LocalTime time, String name, String phone,
            String ownHoldId) {
        Request r = check(serviceId, date, time, name, phone, ownHoldId);
        ServiceOffering service = r.service();

        Appointment draft = new Appointment(null, date, time, time.plusMinutes(service.durationMinutes()),
                r.name(), r.phone(), service.name(), service.durationMinutes(), service.price(),
                Appointment.BOOKED, newToken(), clock.millis());

        // The repository re-checks the overlap atomically, in case someone else booked meanwhile.
        Appointment saved = appointments.createIfFree(draft).orElseThrow(() -> new BookingValidationException(
                Map.of("time", "מישהו הקדים אתכם והשעה נתפסה. בחרו שעה אחרת.")));

        tellBarber("תור חדש: " + describe(saved));
        return saved;
    }

    /** The appointment, only when the id is well formed and the customer's private token matches. */
    public Optional<Appointment> findForCustomer(LocalDate date, String id, String token) {
        if (id == null || !id.matches(ID_PATTERN) || token == null || token.isBlank()) {
            return Optional.empty();
        }
        return appointments.find(date, id).filter(a -> !a.cancelToken().isBlank() && MessageDigest.isEqual(
                a.cancelToken().getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8)));
    }

    /** Returns false when there is no such appointment for this token. */
    public boolean cancelByCustomer(LocalDate date, String id, String token) {
        Optional<Appointment> found = findForCustomer(date, id, token);
        if (found.isEmpty()) {
            return false;
        }
        Appointment a = found.get();
        if (canStillCancel(a)) {
            appointments.cancel(date, id);
            tellBarber("תור בוטל על ידי הלקוח: " + describe(a));
        }
        return true;
    }

    /** A customer can cancel only an active appointment that has not started yet. */
    public boolean canStillCancel(Appointment a) {
        return a.active() && LocalDateTime.of(a.date(), a.start()).isAfter(LocalDateTime.now(clock));
    }

    /** Returns false when there is no such active appointment. */
    public boolean cancelByBarber(LocalDate date, String id) {
        if (id == null || !id.matches(ID_PATTERN)
                || appointments.find(date, id).filter(Appointment::active).isEmpty()) {
            return false;
        }
        appointments.cancel(date, id);
        return true;
    }

    /** Active appointments from today on, ordered by day and time. */
    public List<Appointment> upcoming() {
        LocalDate today = LocalDate.now(clock);
        return appointments.findBetween(today, today.plusDays(settings.get().bookingHorizonDays() + 60L)).stream()
                .filter(Appointment::active)
                .sorted(Comparator.comparing(Appointment::date).thenComparing(Appointment::start))
                .toList();
    }

    private String describe(Appointment a) {
        return a.customerName() + ", " + a.serviceName() + ", " + he.dayName(a.date().getDayOfWeek()) + " "
                + he.numeric(a.date()) + " בשעה " + he.time(a.start()) + ", טלפון " + he.phone(a.phone());
    }

    /** Sent in the background: a slow or failing message must never fail the customer's booking. */
    private void tellBarber(String text) {
        try {
            notifyExecutor.execute(() -> {
                try {
                    notifier.send(text);
                } catch (RuntimeException e) {
                    log.error("Could not notify the barber: {}", text, e);
                }
            });
        } catch (RuntimeException e) {
            log.error("Could not schedule the barber notification: {}", text, e);
        }
    }

    private String newToken() {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Returns the number as 05XXXXXXXX, or null when it is not an Israeli mobile number. */
    static String normalizePhone(String phone) {
        if (phone == null) {
            return null;
        }
        String digits = phone.replaceAll("[\\s()-]", "");
        if (digits.startsWith("+972")) {
            digits = "0" + digits.substring(4);
        } else if (digits.startsWith("972")) {
            digits = "0" + digits.substring(3);
        }
        return digits.matches("05\\d{8}") ? digits : null;
    }
}
