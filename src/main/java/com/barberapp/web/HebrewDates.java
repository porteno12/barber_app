package com.barberapp.web;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Component;

/** Hebrew wording for dates and times. Available in templates as {@code @he}. */
@Component("he")
public class HebrewDates {

    private static final String[] LETTERS = {"א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳"};
    private static final String[] NAMES = {"יום ראשון", "יום שני", "יום שלישי", "יום רביעי", "יום חמישי",
            "יום שישי", "שבת"};
    private static final String[] MONTHS = {"ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי",
            "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר"};
    private static final String[] MONTHS_SHORT = {"ינו׳", "פבר׳", "מרץ", "אפר׳", "מאי", "יוני", "יולי",
            "אוג׳", "ספט׳", "אוק׳", "נוב׳", "דצמ׳"};
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    /** Sunday is 0, Saturday is 6. */
    private static int index(DayOfWeek day) {
        return day.getValue() % 7;
    }

    public String letter(LocalDate date) {
        return LETTERS[index(date.getDayOfWeek())];
    }

    public String dayName(DayOfWeek day) {
        return NAMES[index(day)];
    }

    /** For example: יום שלישי, 1 בדצמבר */
    public String full(LocalDate date) {
        return dayName(date.getDayOfWeek()) + ", " + date.getDayOfMonth() + " ב" + MONTHS[date.getMonthValue() - 1];
    }

    public String monthShort(LocalDate date) {
        return MONTHS_SHORT[date.getMonthValue() - 1];
    }

    /** For example: 1.12 */
    public String numeric(LocalDate date) {
        return date.getDayOfMonth() + "." + date.getMonthValue();
    }

    public String time(LocalTime time) {
        return time == null ? "" : TIME.format(time);
    }

    /** 0501234567 becomes 050-1234567 */
    public String phone(String phone) {
        return phone != null && phone.matches("05\\d{8}") ? phone.substring(0, 3) + "-" + phone.substring(3) : phone;
    }
}
