package com.lenscabin.auth.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.security.Principal;

@Controller
public class HomeController {

    @GetMapping("/")
    public String home() {
        return "redirect:/login";
    }

    @GetMapping("/home")
    @ResponseBody
    public String dashboard(Principal principal) {
        String name = principal != null ? principal.getName() : "unknown";
        return "<html><body style='font-family:sans-serif;max-width:600px;margin:80px auto;text-align:center'>"
             + "<h1>LensCabin Auth Server</h1>"
             + "<p>已登录: <b>" + name + "</b></p>"
             + "<p>OIDC 服务正常运行</p>"
             + "<p><a href='/logout'>退出</a> | <a href='/.well-known/openid-configuration'>OIDC 配置</a></p>"
             + "</body></html>";
    }
}
