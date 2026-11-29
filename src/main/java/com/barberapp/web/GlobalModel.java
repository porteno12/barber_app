package com.barberapp.web;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import com.barberapp.config.AppProperties;

/** Values every page needs. */
@ControllerAdvice
public class GlobalModel {

    private final AppProperties props;

    public GlobalModel(AppProperties props) {
        this.props = props;
    }

    @ModelAttribute("shopName")
    public String shopName() {
        return props.shopName();
    }
}
