package com.barberapp.config;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/** Lets a request into the barber pages only when the session has passed the PIN. */
@Component
public class PinInterceptor implements HandlerInterceptor {

    public static final String SESSION_FLAG = "barber";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        response.setHeader("Cache-Control", "no-store");
        HttpSession session = request.getSession(false);
        if (session != null && Boolean.TRUE.equals(session.getAttribute(SESSION_FLAG))) {
            return true;
        }
        response.sendRedirect(request.getContextPath() + "/barber/login");
        return false;
    }
}
