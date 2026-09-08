package com.lenscabin.site.config;

import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.UserSession;
import com.lenscabin.site.controller.AuthController;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class GlobalModelAdvice {

    @ModelAttribute("user")
    public UserSession user(HttpSession session) {
        UserSession user = AuthController.getCurrentUser(session);
        return user != null ? user : new UserSession();
    }

    @ModelAttribute("site")
    public com.lenscabin.common.entity.Site site() {
        return TenantFilter.getCurrentSite();
    }
}
