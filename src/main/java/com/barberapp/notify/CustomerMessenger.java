package com.barberapp.notify;

/** Delivers a short text message to a customer's mobile phone. Implementations may throw. */
public interface CustomerMessenger {

    /** @param phone an Israeli mobile number as 05XXXXXXXX */
    void send(String phone, String text);
}
