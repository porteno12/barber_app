package com.barberapp.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.barberapp.notify.BarberNotifier;
import com.barberapp.notify.CustomerMessenger;
import com.barberapp.notify.LogOnlyCustomerMessenger;
import com.barberapp.notify.TwilioCustomerMessenger;
import com.barberapp.notify.LogOnlyBarberNotifier;
import com.barberapp.notify.TwilioBarberNotifier;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WebConfig.class);

    private final PinInterceptor pinInterceptor;

    public WebConfig(PinInterceptor pinInterceptor) {
        this.pinInterceptor = pinInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(pinInterceptor)
                .addPathPatterns("/barber", "/barber/**")
                .excludePathPatterns("/barber/login");
    }

    @Bean
    public BarberNotifier barberNotifier(AppProperties props) {
        if (props.notifications().configured()) {
            log.info("Notifications: Twilio, channel {}", props.notifications().channel());
            return new TwilioBarberNotifier(props.notifications());
        }
        log.warn("Notifications: log only. Set TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, TWILIO_FROM and "
                + "BARBER_PHONE to send real messages to the barber.");
        return new LogOnlyBarberNotifier();
    }

    @Bean
    public CustomerMessenger customerMessenger(AppProperties props) {
        if (props.notifications().canSend()) {
            return new TwilioCustomerMessenger(props.notifications());
        }
        log.warn("Confirmation codes: log only. Customers cannot receive their code, so nobody can book. "
                + "Set TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN and TWILIO_FROM. Until then the code of each "
                + "request is written to this log.");
        return new LogOnlyCustomerMessenger();
    }
}
