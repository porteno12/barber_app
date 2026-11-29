package com.barberapp.web;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.barberapp.config.PinGuard;
import com.barberapp.config.PinInterceptor;
import com.barberapp.model.Appointment;
import com.barberapp.model.DaySchedule;
import com.barberapp.model.Settings;
import com.barberapp.service.BookingService;
import com.barberapp.service.SettingsService;
import com.barberapp.service.UserMessageException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/** The barber's pages. Everything except the login is guarded by {@link PinInterceptor}. */
@Controller
@RequestMapping("/barber")
public class BarberController {

    /** Sunday first, as the week runs in Israel. */
    private static final List<DayOfWeek> WEEK = List.of(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY);

    private final PinGuard pinGuard;
    private final BookingService booking;
    private final SettingsService settings;
    private final Clock clock;

    public BarberController(PinGuard pinGuard, BookingService booking, SettingsService settings, Clock clock) {
        this.pinGuard = pinGuard;
        this.booking = booking;
        this.settings = settings;
        this.clock = clock;
    }

    // ---- login ----

    @GetMapping("/login")
    public String loginPage(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession(false);
        if (session != null && Boolean.TRUE.equals(session.getAttribute(PinInterceptor.SESSION_FLAG))) {
            return "redirect:/barber";
        }
        model.addAttribute("lockedMinutes", lockedMinutes());
        return "barber/login";
    }

    @PostMapping("/login")
    public String login(@RequestParam(defaultValue = "") String pin, HttpServletRequest request, Model model) {
        if (pinGuard.check(pin)) {
            request.getSession(true).setAttribute(PinInterceptor.SESSION_FLAG, true);
            request.changeSessionId();
            return "redirect:/barber";
        }
        model.addAttribute("lockedMinutes", lockedMinutes());
        model.addAttribute("wrong", true);
        return "barber/login";
    }

    @PostMapping("/logout")
    public String logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return "redirect:/barber/login";
    }

    private long lockedMinutes() {
        long seconds = pinGuard.lockedSeconds();
        return seconds == 0 ? 0 : (seconds + 59) / 60;
    }

    // ---- agenda ----

    @GetMapping
    public String agenda(Model model) {
        Map<LocalDate, List<Appointment>> byDay = new LinkedHashMap<>();
        for (Appointment a : booking.upcoming()) {
            byDay.computeIfAbsent(a.date(), d -> new java.util.ArrayList<>()).add(a);
        }
        model.addAttribute("byDay", byDay);
        model.addAttribute("today", LocalDate.now(clock));
        model.addAttribute("tab", "agenda");
        return "barber/agenda";
    }

    @PostMapping("/appointments/cancel")
    public String cancelAppointment(@RequestParam String date, @RequestParam String id, RedirectAttributes flash) {
        LocalDate day = parseDate(date);
        if (day != null && booking.cancelByBarber(day, id)) {
            flash.addFlashAttribute("saved", "התור בוטל.");
        } else {
            flash.addFlashAttribute("problem", "התור הזה כבר לא קיים או שכבר בוטל.");
        }
        return "redirect:/barber";
    }

    // ---- hours ----

    @GetMapping("/hours")
    public String hours(Model model) {
        Settings s = settings.get();
        Map<DayOfWeek, DaySchedule> rows = new LinkedHashMap<>();
        WEEK.forEach(day -> rows.put(day, s.day(day)));
        model.addAttribute("rows", rows);
        model.addAttribute("closedDates", s.closedDates().tailSet(LocalDate.now(clock)));
        model.addAttribute("today", LocalDate.now(clock));
        model.addAttribute("tab", "hours");
        return "barber/hours";
    }

    @PostMapping("/hours")
    public String saveHours(@RequestParam Map<String, String> params, RedirectAttributes flash) {
        try {
            Map<DayOfWeek, DaySchedule> weekly = new EnumMap<>(DayOfWeek.class);
            for (DayOfWeek day : WEEK) {
                String key = day.name();
                LocalTime breakStart = parseTime(params.get("breakStart_" + key));
                LocalTime breakEnd = parseTime(params.get("breakEnd_" + key));
                if ((breakStart == null) != (breakEnd == null)) {
                    throw new UserMessageException(new HebrewDates().dayName(day)
                            + ": להפסקה צריך גם שעת התחלה וגם שעת סיום, או להשאיר את שתיהן ריקות.");
                }
                LocalTime start = parseTime(params.get("start_" + key));
                LocalTime end = parseTime(params.get("end_" + key));
                boolean open = params.containsKey("open_" + key);
                if (open && (start == null || end == null)) {
                    throw new UserMessageException(new HebrewDates().dayName(day)
                            + ": ליום פתוח צריך שעת התחלה ושעת סיום.");
                }
                DaySchedule previous = settings.get().day(day);
                weekly.put(day, new DaySchedule(open,
                        start != null ? start : previous.start(),
                        end != null ? end : previous.end(),
                        breakStart, breakEnd));
            }
            settings.updateWeekly(weekly);
            flash.addFlashAttribute("saved", "שעות הפעילות נשמרו.");
        } catch (UserMessageException e) {
            flash.addFlashAttribute("problem", e.getMessage());
        }
        return "redirect:/barber/hours";
    }

    @PostMapping("/closed-dates")
    public String addClosedDate(@RequestParam(defaultValue = "") String date, RedirectAttributes flash) {
        LocalDate day = parseDate(date);
        if (day == null || day.isBefore(LocalDate.now(clock))) {
            flash.addFlashAttribute("problem", "בחרו תאריך מהיום והלאה.");
        } else {
            settings.addClosedDate(day);
            flash.addFlashAttribute("saved", "היום נסגר להזמנות. תורים שכבר נקבעו בו נשארים.");
        }
        return "redirect:/barber/hours";
    }

    @PostMapping("/closed-dates/delete")
    public String removeClosedDate(@RequestParam String date, RedirectAttributes flash) {
        LocalDate day = parseDate(date);
        if (day != null) {
            settings.removeClosedDate(day);
            flash.addFlashAttribute("saved", "היום נפתח שוב להזמנות.");
        }
        return "redirect:/barber/hours";
    }

    // ---- services ----

    @GetMapping("/services")
    public String services(Model model) {
        model.addAttribute("services", settings.get().services());
        model.addAttribute("tab", "services");
        return "barber/services";
    }

    @PostMapping("/services")
    public String saveService(@RequestParam(defaultValue = "") String id, @RequestParam(defaultValue = "") String name,
            @RequestParam(defaultValue = "") String durationMinutes, @RequestParam(defaultValue = "") String price,
            RedirectAttributes flash) {
        try {
            settings.saveService(id, name, parseInt(durationMinutes, "משך השירות"), parseInt(price, "המחיר"));
            flash.addFlashAttribute("saved", id.isBlank() ? "השירות נוסף." : "השירות נשמר.");
        } catch (UserMessageException e) {
            flash.addFlashAttribute("problem", e.getMessage());
        }
        return "redirect:/barber/services";
    }

    @PostMapping("/services/delete")
    public String deleteService(@RequestParam String id, RedirectAttributes flash) {
        try {
            settings.deleteService(id);
            flash.addFlashAttribute("saved", "השירות הוסר. תורים שכבר נקבעו לא השתנו.");
        } catch (UserMessageException e) {
            flash.addFlashAttribute("problem", e.getMessage());
        }
        return "redirect:/barber/services";
    }

    // ---- parsing ----

    private static int parseInt(String text, String what) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            throw new UserMessageException(what + " צריך להיות מספר שלם.");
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
