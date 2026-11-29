package com.barberapp.service;

/** A problem with what the barber entered. The message is Hebrew text that is shown on the page. */
public class UserMessageException extends RuntimeException {

    public UserMessageException(String message) {
        super(message);
    }
}
