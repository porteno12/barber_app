package com.barberapp.notify;

import com.barberapp.config.AppProperties;

/** Sends a message to a customer through Twilio, on the same channel and sender as the barber's messages. */
public class TwilioCustomerMessenger implements CustomerMessenger {

    private final TwilioMessages twilio;

    public TwilioCustomerMessenger(AppProperties.Notify config) {
        this.twilio = new TwilioMessages(config, "https://api.twilio.com");
    }

    @Override
    public void send(String phone, String text) {
        twilio.send(twilio.address(phone), text);
    }
}
