package com.barberapp.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Used when Twilio is not configured: the message goes to the server log instead of a phone. */
public class LogOnlyCustomerMessenger implements CustomerMessenger {

    private static final Logger log = LoggerFactory.getLogger(LogOnlyCustomerMessenger.class);

    @Override
    public void send(String phone, String text) {
        log.info("Message to customer {} (not sent, Twilio is not configured): {}", phone, text);
    }
}
