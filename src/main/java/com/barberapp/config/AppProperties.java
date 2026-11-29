package com.barberapp.config;

import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app")
public record AppProperties(
        @DefaultValue("המספרה") String shopName,
        @DefaultValue("auto") String storage,
        @DefaultValue("Asia/Jerusalem") ZoneId timezone,
        @DefaultValue Barber barber,
        @DefaultValue Firebase firebase,
        @DefaultValue Notify notifications) {

    public record Barber(@DefaultValue("1234") String pin) {
    }

    public record Firebase(@DefaultValue("") String credentialsPath, @DefaultValue("") String databaseUrl) {

        public boolean configured() {
            return !credentialsPath.isBlank() && !databaseUrl.isBlank();
        }
    }

    public record Notify(
            @DefaultValue("sms") String channel,
            @DefaultValue("") String twilioAccountSid,
            @DefaultValue("") String twilioAuthToken,
            @DefaultValue("") String from,
            @DefaultValue("") String barberPhone) {

        /** Everything needed to message the barber. */
        public boolean configured() {
            return canSend() && !barberPhone.isBlank();
        }

        /** Enough to send a message to any number, such as a customer's confirmation code. */
        public boolean canSend() {
            return !twilioAccountSid.isBlank() && !twilioAuthToken.isBlank() && !from.isBlank();
        }
    }
}
