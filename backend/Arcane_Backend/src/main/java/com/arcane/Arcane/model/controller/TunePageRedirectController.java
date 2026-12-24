package com.arcane.Arcane.model.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriComponentsBuilder;

@Controller
public class TunePageRedirectController {
    @Value("${app.oauth2.redirect-uri:http://localhost:3000/oauth/callback}")
    private String frontendCallback;

    @GetMapping("/tune.html")
    public String redirect(@RequestParam(required = false) String puuid) {
        var target = UriComponentsBuilder.fromUriString(frontendCallback)
                .replacePath("/admin/tune").replaceQuery(null).fragment(null);
        if (puuid != null && !puuid.isBlank()) {
            return "redirect:" + target.queryParam("puuid", "{puuid}").encode().buildAndExpand(puuid).toUriString();
        }
        return "redirect:" + target.build().toUriString();
    }
}
