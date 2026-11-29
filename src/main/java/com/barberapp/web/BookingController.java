package com.barberapp.web;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import com.barberapp.model.Appointment;
import com.barberapp.model.ServiceOffering;
import com.barberapp.service.AvailabilityService;
import com.barberapp.service.BookingService;
import com.barberapp.service.BookingValidationException;
import com.barberapp.service.BookingVerification;
import com.barberapp.service.VerificationException;
import com.barberapp.service.SettingsService;

import jakarta.servlet.http.HttpServletResponse;

/** The customer's pages: booking, the list of free times, the SMS code, and the confirmation with its cancel link. */
@Controller
public class BookingController {

    private final SettingsService settings;
    private final AvailabilityService availability;
    private final BookingService booking;
    private final BookingVerification verification;
    private final HebrewDates he;

    public BookingController(SettingsService settings, AvailabilityService availability, BookingService booking,
            BookingVerification verification, HebrewDates he) {
        this.settings = settings;
        this.availability = availability;
        this.booking = booking;
        this.verification = verification;
        this.he = he;
    }

    @GetMapping("/")
    public String page(Model model) {
        fill(model, new BookingForm(), Map.of());
        return "booking";
    }

    /** HTML fragment with the free start times, loaded by the page when a service and a day are chosen. */
    @GetMapping("/slots")
    public String slots(@RequestParam(defaultValue = "") String serviceId,
            @RequestParam(defaultValue = "") String date, Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("slotGroups", slotGroups(serviceId, date));
        model.addAttribute("selectedTime", "");
        return "fragments/slots :: slots";
    }

    /** Nothing is booked here: the time is held and a code is sent to the customer's phone. */
    @PostMapping("/book")
    public String book(@ModelAttribute BookingForm form, Model model, HttpServletResponse response) {
        try {
            BookingVerification.Pending pending = verification.start(form.getServiceId(),
                    parseDate(form.getDate()), parseTime(form.getTime()), form.getName(), form.getPhone());
            return "redirect:" + verifyPath(pending.id());
        } catch (BookingValidationException e) {
            response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
            if (e.errors().containsKey("time")) {
                form.setTime("");
            }
            fill(model, form, e.errors());
            return "booking";
        }
    }

    @GetMapping("/verify/{id}")
    public String verifyPage(@PathVariable String id, @RequestParam(required = false) String resent,
            Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Optional<BookingVerification.Pending> pending = verification.find(id);
        if (pending.isEmpty()) {
            return gone(model, response, null);
        }
        if (resent != null) {
            model.addAttribute("saved", "שלחנו קוד חדש.");
        }
        return verifyView(model, pending.get(), null);
    }

    /** The appointment is booked only here, when the code from the SMS is right. */
    @PostMapping("/verify/{id}")
    public String verify(@PathVariable String id, @RequestParam(defaultValue = "") String code, Model model,
            HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        try {
            return "redirect:" + confirmationPath(verification.confirm(id, code));
        } catch (VerificationException e) {
            Optional<BookingVerification.Pending> pending = verification.find(id);
            if (e.reason() != VerificationException.Reason.WRONG_CODE || pending.isEmpty()) {
                return gone(model, response, null);
            }
            response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
            String left = e.attemptsLeft() == 1 ? "נשאר ניסיון אחד." : "נשארו " + e.attemptsLeft() + " ניסיונות.";
            return verifyView(model, pending.get(), "הקוד לא נכון. " + left);
        } catch (BookingValidationException e) {
            return gone(model, response, e.errors().values().stream().findFirst().orElse(null));
        }
    }

    @PostMapping("/verify/{id}/resend")
    public String resend(@PathVariable String id, Model model, HttpServletResponse response) {
        try {
            verification.resend(id);
            return "redirect:" + verifyPath(id) + "?resent";
        } catch (VerificationException e) {
            Optional<BookingVerification.Pending> pending = verification.find(id);
            if (pending.isEmpty()) {
                return gone(model, response, null);
            }
            return verifyView(model, pending.get(), "אי אפשר לשלוח קוד חדש כרגע. נסו שוב בעוד חצי דקה.");
        }
    }

    private String verifyView(Model model, BookingVerification.Pending pending, String problem) {
        model.addAttribute("p", pending);
        model.addAttribute("dayText", he.full(pending.date()));
        model.addAttribute("maskedPhone", pending.phone().substring(0, 3) + "-•••" + pending.phone().substring(6));
        model.addAttribute("problem", problem);
        return "verify";
    }

    /** The request ran out of time or of tries, or the time was taken: the customer starts again. */
    private String gone(Model model, HttpServletResponse response, String reason) {
        response.setStatus(HttpStatus.GONE.value());
        model.addAttribute("reason", reason);
        return "verify-gone";
    }

    private static String verifyPath(String id) {
        return UriComponentsBuilder.fromPath("/verify/{id}").buildAndExpand(id).encode().toUriString();
    }

    @GetMapping("/booking/{date}/{id}")
    public String confirmation(@PathVariable String date, @PathVariable String id,
            @RequestParam(name = "t", defaultValue = "") String token, Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Appointment a = find(date, id, token);
        model.addAttribute("a", a);
        model.addAttribute("token", token);
        model.addAttribute("canCancel", booking.canStillCancel(a));
        model.addAttribute("dayText", he.full(a.date()));
        return "confirmation";
    }

    @PostMapping("/booking/{date}/{id}/cancel")
    public String cancel(@PathVariable String date, @PathVariable String id,
            @RequestParam(name = "t", defaultValue = "") String token) {
        Appointment a = find(date, id, token);
        booking.cancelByCustomer(a.date(), a.id(), token);
        return "redirect:" + confirmationPath(a);
    }

    private Appointment find(String date, String id, String token) {
        LocalDate day = parseDate(date);
        Optional<Appointment> found = day == null ? Optional.empty() : booking.findForCustomer(day, id, token);
        return found.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static String confirmationPath(Appointment a) {
        return UriComponentsBuilder.fromPath("/booking/{date}/{id}")
                .queryParam("t", a.cancelToken())
                .buildAndExpand(a.date(), a.id())
                .encode()
                .toUriString();
    }

    private void fill(Model model, BookingForm form, Map<String, String> errors) {
        model.addAttribute("form", form);
        model.addAttribute("errors", errors);
        model.addAttribute("services", settings.get().services());
        model.addAttribute("days", availability.days());
        boolean chosen = !form.getServiceId().isBlank() && !form.getDate().isBlank();
        model.addAttribute("slotsLoaded", chosen);
        model.addAttribute("slotGroups", chosen ? slotGroups(form.getServiceId(), form.getDate()) : List.of());
        model.addAttribute("selectedTime", form.getTime());
    }

    /** Free times of one part of the day, as shown to the customer. */
    public record SlotGroup(String label, String icon, List<String> times) {
    }

    /** Free start times split into morning, afternoon and evening. Parts with no free time are left out. */
    private List<SlotGroup> slotGroups(String serviceId, String date) {
        Optional<ServiceOffering> service = settings.get().service(serviceId);
        LocalDate day = parseDate(date);
        if (service.isEmpty() || day == null) {
            return List.of();
        }
        List<LocalTime> free = availability.freeSlots(day, service.get().durationMinutes());
        LocalTime noon = LocalTime.NOON;
        LocalTime evening = LocalTime.of(17, 0);
        List<SlotGroup> groups = new ArrayList<>();
        addGroup(groups, "בוקר", "sun", free.stream().filter(t -> t.isBefore(noon)));
        addGroup(groups, "צהריים", "sun", free.stream().filter(t -> !t.isBefore(noon) && t.isBefore(evening)));
        addGroup(groups, "ערב", "moon", free.stream().filter(t -> !t.isBefore(evening)));
        return groups;
    }

    private void addGroup(List<SlotGroup> groups, String label, String icon, Stream<LocalTime> times) {
        List<String> list = times.map(he::time).toList();
        if (!list.isEmpty()) {
            groups.add(new SlotGroup(label, icon, list));
        }
    }

    private static LocalDate parseDate(String text) {
        try {
            return text == null || text.isBlank() ? null : LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalTime parseTime(String text) {
        try {
            return text == null || text.isBlank() ? null : LocalTime.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
