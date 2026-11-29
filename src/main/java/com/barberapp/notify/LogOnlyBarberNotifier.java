package com.barberapp.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Used when Twilio is not configured: the message goes to the server log instead of a phone. */
public class LogOnlyBarberNotifier implements BarberNotifier {

    private static final Logger log = LoggerFactory.getLogger(LogOnlyBarberNotifier.class);

    @Override
    public void send(String text) {
        log.info("Message to barber (not sent, Twilio is not configured): {}", text);
    }
}
