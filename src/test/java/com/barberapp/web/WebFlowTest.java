package com.barberapp.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.barberapp.notify.CustomerMessenger;
import com.barberapp.service.AvailabilityService;

@SpringBootTest(properties = {"app.storage=memory", "app.barber.pin=4321"})
class WebFlowTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private AvailabilityService availability;
    /** Stands in for Twilio, so the test can read the code a customer would get by SMS. */
    @MockitoBean
    private CustomerMessenger messenger;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    /** An open day after today, so the test does not depend on the time of day it runs at. */
    private LocalDate openDay() {
        return availability.days().stream()
                .filter(d -> d.open() && !d.today())
                .map(AvailabilityService.DayOption::date)
                .findFirst().orElseThrow();
    }

    /** Asks for an appointment and returns the address of the page that waits for the SMS code. */
    private String request(LocalDate day, String time, String name, String phone) throws Exception {
        String location = mvc.perform(post("/book").param("serviceId", "haircut").param("date", day.toString())
                        .param("time", time).param("name", name).param("phone", phone))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(location).startsWith("/verify/");
        return location;
    }

    /** The code in the last message sent to a customer. */
    private String lastCode() {
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        Mockito.verify(messenger, Mockito.atLeastOnce()).send(Mockito.anyString(), text.capture());
        Matcher m = Pattern.compile("\\d{6}").matcher(text.getValue());
        assertThat(m.find()).isTrue();
        return m.group();
    }

    /** Asks for an appointment and confirms it with the code. Returns the confirmation page's address. */
    private String book(LocalDate day, String time, String name, String phone) throws Exception {
        String verify = request(day, time, name, phone);
        return mvc.perform(post(verify).param("code", lastCode()))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
    }

    private MockHttpSession loggedIn() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/barber/login").param("pin", "4321").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/barber"));
        return session;
    }

    @Test
    void customerBooksSeesConfirmationAndCancels() throws Exception {
        LocalDate day = openDay();
        List<LocalTime> free = availability.freeSlots(day, 30);
        String time = free.get(2).toString();

        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(containsString("תספורת + זקן")));

        mvc.perform(get("/slots").param("serviceId", "haircut").param("date", day.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"" + time + "\"")));

        // asking for the time books nothing yet: it is held, and the barber's list stays empty
        String verify = request(day, time, "דני כהן", "050-1234567");
        mvc.perform(get(verify)).andExpect(status().isOk())
                .andExpect(content().string(containsString("050-•••4567")));
        mvc.perform(get("/slots").param("serviceId", "haircut").param("date", day.toString()))
                .andExpect(content().string(not(containsString("value=\"" + time + "\""))));
        mvc.perform(get("/barber").session(loggedIn()))
                .andExpect(content().string(not(containsString("דני כהן"))));

        String code = lastCode();
        String wrong = code.equals("000000") ? "111111" : "000000";
        mvc.perform(post(verify).param("code", wrong)).andExpect(status().isUnprocessableEntity())
                .andExpect(content().string(containsString("הקוד לא נכון")));

        String location = mvc.perform(post(verify).param("code", code))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(location).startsWith("/booking/" + day + "/").contains("?t=");
        mvc.perform(get(verify)).andExpect(status().isGone());

        mvc.perform(get(location)).andExpect(status().isOk())
                .andExpect(content().string(containsString("התור נקבע")))
                .andExpect(content().string(containsString("דני כהן")));

        // the time is gone for the next customer, and a second try is refused on the form
        mvc.perform(get("/slots").param("serviceId", "haircut").param("date", day.toString()))
                .andExpect(content().string(not(containsString("value=\"" + time + "\""))));
        mvc.perform(post("/book").param("serviceId", "haircut").param("date", day.toString())
                        .param("time", time).param("name", "יוסי").param("phone", "0527654321"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().string(containsString("כבר לא פנויה")));

        // a wrong token shows nothing
        String withoutToken = location.substring(0, location.indexOf('?'));
        mvc.perform(get(withoutToken).param("t", "guess")).andExpect(status().isNotFound());

        String token = location.substring(location.indexOf("?t=") + 3);
        mvc.perform(post(withoutToken + "/cancel").param("t", token)).andExpect(status().is3xxRedirection());
        mvc.perform(get(location)).andExpect(content().string(containsString("התור בוטל")));
        mvc.perform(get("/slots").param("serviceId", "haircut").param("date", day.toString()))
                .andExpect(content().string(containsString("value=\"" + time + "\"")));
    }

    @Test
    void invalidDetailsComeBackWithMessagesAndKeepTheChoices() throws Exception {
        LocalDate day = openDay();
        String time = availability.freeSlots(day, 30).getFirst().toString();

        mvc.perform(post("/book").param("serviceId", "haircut").param("date", day.toString())
                        .param("time", time).param("name", "דני").param("phone", "123"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().string(containsString("כתבו מספר נייד ישראלי")))
                .andExpect(content().string(containsString("value=\"דני\"")))
                .andExpect(content().string(containsString("value=\"" + time + "\" checked")));
    }

    @Test
    void barberPagesNeedThePin() throws Exception {
        mvc.perform(get("/barber")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/barber/login"));
        mvc.perform(get("/barber/hours")).andExpect(redirectedUrl("/barber/login"));
        mvc.perform(post("/barber/services").param("name", "גילוח").param("durationMinutes", "20")
                .param("price", "40")).andExpect(redirectedUrl("/barber/login"));

        mvc.perform(post("/barber/login").param("pin", "0000")).andExpect(status().isOk())
                .andExpect(content().string(containsString("הקוד לא נכון")));

        MockHttpSession session = loggedIn();
        mvc.perform(get("/barber").session(session)).andExpect(status().isOk());
        mvc.perform(get("/barber/hours").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("יום ראשון")));
    }

    @Test
    void barberSeesBookingsEditsServicesAndClosesADay() throws Exception {
        MockHttpSession session = loggedIn();
        LocalDate day = openDay();
        String time = availability.freeSlots(day, 30).getLast().toString();
        book(day, time, "רונית לוי", "0541112233");

        mvc.perform(get("/barber").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("רונית לוי")))
                .andExpect(content().string(containsString("054-1112233")));

        mvc.perform(post("/barber/services").session(session).param("name", "גילוח").param("durationMinutes", "20")
                .param("price", "40")).andExpect(redirectedUrl("/barber/services"));
        mvc.perform(get("/")).andExpect(content().string(containsString("גילוח")));

        mvc.perform(post("/barber/services").session(session).param("name", "").param("durationMinutes", "20")
                .param("price", "40")).andExpect(redirectedUrl("/barber/services"));
        mvc.perform(get("/barber/services").session(session)).andExpect(status().isOk());

        mvc.perform(post("/barber/closed-dates").session(session).param("date", day.toString()))
                .andExpect(redirectedUrl("/barber/hours"));
        mvc.perform(get("/slots").param("serviceId", "haircut").param("date", day.toString()))
                .andExpect(content().string(containsString("אין שעות פנויות")));
        mvc.perform(post("/barber/closed-dates/delete").session(session).param("date", day.toString()))
                .andExpect(redirectedUrl("/barber/hours"));
        mvc.perform(get("/slots").param("serviceId", "haircut").param("date", day.toString()))
                .andExpect(content().string(containsString("name=\"time\"")));

        mvc.perform(post("/barber/hours").session(session)
                        .param("open_SUNDAY", "on").param("start_SUNDAY", "12:00").param("end_SUNDAY", "10:00"))
                .andExpect(redirectedUrl("/barber/hours"));
        mvc.perform(get("/barber/hours").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"09:00\"")));
    }
}
