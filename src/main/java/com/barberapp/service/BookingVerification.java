package com.barberapp.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.barberapp.config.AppProperties;
import com.barberapp.model.Appointment;
import com.barberapp.notify.CustomerMessenger;
import com.barberapp.service.VerificationException.Reason;

/**
 * The step between asking for an appointment and getting it: the customer receives a code by SMS
 * and the appointment is booked only when they type it. Until then the time is held for them.
 * Requests live in memory only, so a restart makes waiting customers start again.
 */
@Service
public class BookingVerification {

    static final Duration TIME_TO_CONFIRM = Duration.ofMinutes(10);
    static final Duration RESEND_WAIT = Duration.ofSeconds(30);
    static final int MAX_WRONG_CODES = 5;
    static final int MAX_SENDS_PER_REQUEST = 3;
    /** Limits on messages per hour, so the form cannot be used to pester a number or run up the SMS bill. */
    static final int MAX_REQUESTS_PER_PHONE_PER_HOUR = 3;
    static final int MAX_SENDS_PER_HOUR = 60;

    private static final Logger log = LoggerFactory.getLogger(BookingVerification.class);
    private static final long HOUR = Duration.ofHours(1).toMillis();

    /** A request that waits for its code, as shown to the customer. */
    public record Pending(String id, String serviceName, LocalDate date, LocalTime time, String phone,
            int minutesLeft, boolean canResend) {
    }

    private static final class Entry {
        String id;
        String serviceId;
        String serviceName;
        LocalDate date;
        LocalTime time;
        String name;
        String phone;
        String code;
        long expiresAt;
        long lastSentAt;
        int sends;
        int wrongCodes;
    }

    private final BookingService booking;
    private final SlotHolds holds;
    private final CustomerMessenger messenger;
    private final Clock clock;
    private final String shopName;
    private final SecureRandom random = new SecureRandom();

    private final Map<String, Entry> entries = new HashMap<>();
    private final Map<String, List<Long>> requestsByPhone = new HashMap<>();
    private final Deque<Long> sendTimes = new ArrayDeque<>();

    public BookingVerification(BookingService booking, SlotHolds holds, CustomerMessenger messenger, Clock clock,
            AppProperties props) {
        this.booking = booking;
        this.holds = holds;
        this.messenger = messenger;
        this.clock = clock;
        this.shopName = props.shopName();
    }

    /**
     * Checks the request, holds its time and sends the code. Nothing is booked yet. Throws
     * {@link BookingValidationException} when the details are wrong, the time is not free, or the
     * code could not be sent.
     */
    public synchronized Pending start(String serviceId, LocalDate date, LocalTime time, String name, String phone) {
        long now = clock.millis();
        forgetOld(now);

        // A customer who goes back and asks again replaces their own earlier request.
        String cleanPhone = BookingService.normalizePhone(phone);
        Entry earlier = cleanPhone == null ? null
                : entries.values().stream().filter(e -> e.phone.equals(cleanPhone)).findFirst().orElse(null);

        BookingService.Request r = booking.check(serviceId, date, time, name, phone,
                earlier == null ? null : earlier.id);

        List<Long> recent = requestsByPhone.computeIfAbsent(r.phone(), p -> new ArrayList<>());
        if (recent.size() >= MAX_REQUESTS_PER_PHONE_PER_HOUR || sendTimes.size() >= MAX_SENDS_PER_HOUR) {
            throw new BookingValidationException(
                    Map.of("phone", "נשלחו יותר מדי קודים. נסו שוב בעוד שעה, או התקשרו למספרה."));
        }
        if (earlier != null) {
            drop(earlier);
        }

        Entry e = new Entry();
        e.id = newId();
        e.serviceId = r.service().id();
        e.serviceName = r.service().name();
        e.date = r.date();
        e.time = r.time();
        e.name = r.name();
        e.phone = r.phone();
        e.expiresAt = now + TIME_TO_CONFIRM.toMillis();
        if (!holds.tryHold(e.id, r.slot(), TIME_TO_CONFIRM)) {
            throw new BookingValidationException(Map.of("time", "השעה הזאת כבר לא פנויה. בחרו שעה אחרת."));
        }
        entries.put(e.id, e);
        recent.add(now);

        try {
            sendCode(e, now);
        } catch (RuntimeException ex) {
            log.error("Could not send the confirmation code to {}", e.phone, ex);
            drop(e);
            throw new BookingValidationException(
                    Map.of("phone", "לא הצלחנו לשלוח הודעה למספר הזה. בדקו אותו ונסו שוב."));
        }
        return view(e, now);
    }

    /** The waiting request, when it exists and still has time. */
    public synchronized Optional<Pending> find(String id) {
        long now = clock.millis();
        return Optional.ofNullable(live(id, now)).map(e -> view(e, now));
    }

    /**
     * Books the appointment when the code is right. Throws {@link VerificationException} when the
     * code is wrong or the request is gone, and {@link BookingValidationException} when the
     * appointment can no longer be booked.
     */
    public synchronized Appointment confirm(String id, String code) {
        Entry e = live(id, clock.millis());
        if (e == null) {
            throw new VerificationException(Reason.GONE, 0);
        }
        String digits = code == null ? "" : code.replaceAll("\\D", "");
        if (!MessageDigest.isEqual(e.code.getBytes(StandardCharsets.UTF_8), digits.getBytes(StandardCharsets.UTF_8))) {
            e.wrongCodes++;
            if (e.wrongCodes >= MAX_WRONG_CODES) {
                drop(e);
                throw new VerificationException(Reason.GONE, 0);
            }
            throw new VerificationException(Reason.WRONG_CODE, MAX_WRONG_CODES - e.wrongCodes);
        }
        try {
            Appointment saved = booking.book(e.serviceId, e.date, e.time, e.name, e.phone, e.id);
            drop(e);
            return saved;
        } catch (BookingValidationException ex) {
            drop(e);
            throw ex;
        }
    }

    /** Sends a fresh code for a waiting request. The earlier code stops working. */
    public synchronized void resend(String id) {
        long now = clock.millis();
        forgetOld(now);
        Entry e = live(id, now);
        if (e == null) {
            throw new VerificationException(Reason.GONE, 0);
        }
        if (!canResend(e, now) || sendTimes.size() >= MAX_SENDS_PER_HOUR) {
            throw new VerificationException(Reason.CANNOT_RESEND, 0);
        }
        try {
            sendCode(e, now);
        } catch (RuntimeException ex) {
            log.error("Could not resend the confirmation code to {}", e.phone, ex);
            throw new VerificationException(Reason.CANNOT_RESEND, 0);
        }
    }

    private void sendCode(Entry e, long now) {
        e.code = String.format("%06d", random.nextInt(1_000_000));
        e.wrongCodes = 0;
        messenger.send(e.phone, "קוד האישור לתור ב" + shopName + ": " + e.code);
        e.sends++;
        e.lastSentAt = now;
        sendTimes.add(now);
    }

    private static boolean canResend(Entry e, long now) {
        return e.sends < MAX_SENDS_PER_REQUEST && now - e.lastSentAt >= RESEND_WAIT.toMillis();
    }

    private Entry live(String id, long now) {
        Entry e = id == null ? null : entries.get(id);
        if (e != null && e.expiresAt <= now) {
            drop(e);
            return null;
        }
        return e;
    }

    private void drop(Entry e) {
        entries.remove(e.id);
        holds.release(e.id);
    }

    private void forgetOld(long now) {
        new ArrayList<>(entries.values()).stream().filter(e -> e.expiresAt <= now).forEach(this::drop);
        requestsByPhone.values().forEach(times -> times.removeIf(t -> now - t >= HOUR));
        requestsByPhone.values().removeIf(List::isEmpty);
        while (!sendTimes.isEmpty() && now - sendTimes.peekFirst() >= HOUR) {
            sendTimes.removeFirst();
        }
    }

    private static Pending view(Entry e, long now) {
        int minutesLeft = (int) Math.max(1, Math.ceil((e.expiresAt - now) / 60_000.0));
        return new Pending(e.id, e.serviceName, e.date, e.time, e.phone, minutesLeft,
                e.sends < MAX_SENDS_PER_REQUEST);
    }

    private String newId() {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
