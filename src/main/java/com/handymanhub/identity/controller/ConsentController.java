package com.handymanhub.identity.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Public: the text has to be readable before the worker has an account or a PIN.
@RestController
@RequestMapping("/api/v1/consent")
public class ConsentController {

    public record ConsentText(String version, String language, String text) {}

    private final Map<String, ConsentText> texts = new HashMap<>();

    // Read at startup, so a version without its text files fails the deploy.
    public ConsentController(@Value("${consent.current-version}") String version) {
        for (String language : List.of("hi", "en")) {
            texts.put(language, new ConsentText(version, language, read(version, language)));
        }
    }

    @GetMapping("/current")
    public ConsentText current(@RequestParam(required = false) String lang) {
        ConsentText text = lang == null ? null : texts.get(lang);
        if (text == null) {
            throw new IllegalArgumentException("lang must be hi or en");
        }
        return text;
    }

    private static String read(String version, String language) {
        try {
            return new ClassPathResource("consent/" + version + "." + language + ".md")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
