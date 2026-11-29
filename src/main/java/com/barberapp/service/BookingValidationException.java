package com.barberapp.service;

import java.util.Map;

/** A booking was refused. Keys are form fields (service, date, time, name, phone), values are Hebrew messages. */
public class BookingValidationException extends RuntimeException {

    private final transient Map<String, String> errors;

    public BookingValidationException(Map<String, String> errors) {
        super("Booking refused: " + errors.keySet());
        this.errors = Map.copyOf(errors);
    }

    public Map<String, String> errors() {
        return errors;
    }
}
