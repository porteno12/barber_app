package com.barberapp.notify;

import com.barberapp.config.AppProperties;

/** Sends an SMS or a WhatsApp message to the barber through Twilio's Messages API. */
public class TwilioBarberNotifier implements BarberNotifier {

    private final TwilioMessages twilio;
    private final String to;

    public TwilioBarberNotifier(AppProperties.Notify config) {
        this(config, "https://api.twilio.com");
    }

    TwilioBarberNotifier(AppProperties.Notify config, String baseUrl) {
        this.twilio = new TwilioMessages(config, baseUrl);
        this.to = twilio.address(config.barberPhone());
    }

    @Override
    public void send(String text) {
        twilio.send(to, text);
    }

    String from() {
        return twilio.from();
    }

    String to() {
        return to;
    }

    static String toInternational(String number) {
        return TwilioMessages.toInternational(number);
    }
}
