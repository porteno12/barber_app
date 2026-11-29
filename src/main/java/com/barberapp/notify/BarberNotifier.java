package com.barberapp.notify;

/** Delivers a short text message to the barber. Implementations may throw; callers handle failures. */
public interface BarberNotifier {

    void send(String text);
}
