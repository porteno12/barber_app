package com.barberapp.notify;

import java.time.Duration;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import com.barberapp.config.AppProperties;

/** Sends SMS or WhatsApp messages through Twilio's Messages API. */
class TwilioMessages {

    private final RestClient client;
    private final String accountSid;
    private final String prefix;
    private final String from;

    TwilioMessages(AppProperties.Notify config, String baseUrl) {
        boolean whatsapp = "whatsapp".equalsIgnoreCase(config.channel().trim());
        this.prefix = whatsapp ? "whatsapp:" : "";
        this.accountSid = config.twilioAccountSid();
        this.from = prefix + stripPrefix(config.from());
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(Duration.ofSeconds(5));
        http.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder()
                .requestFactory(http)
                .baseUrl(baseUrl)
                .defaultHeaders(h -> h.setBasicAuth(config.twilioAccountSid(), config.twilioAuthToken()))
                .build();
    }

    /** @param to an address made by {@link #address(String)} */
    void send(String to, String text) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", to);
        form.add("From", from);
        form.add("Body", text);
        client.post()
                .uri("/2010-04-01/Accounts/{sid}/Messages.json", accountSid)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity();
    }

    String from() {
        return from;
    }

    /** The number the way Twilio wants it for the configured channel. */
    String address(String number) {
        return prefix + toInternational(stripPrefix(number));
    }

    private static String stripPrefix(String number) {
        String n = number.trim();
        return n.startsWith("whatsapp:") ? n.substring("whatsapp:".length()) : n;
    }

    /** Twilio needs +972... ; accept a local Israeli number such as 050-1234567 too. */
    static String toInternational(String number) {
        String digits = number.replaceAll("[\\s()-]", "");
        if (digits.startsWith("+")) {
            return digits;
        }
        if (digits.startsWith("0")) {
            return "+972" + digits.substring(1);
        }
        return "+" + digits;
    }
}
