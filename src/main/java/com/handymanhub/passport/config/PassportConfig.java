package com.handymanhub.passport.config;

import com.handymanhub.passport.token.PassportKeys;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(PassportProperties.class)
public class PassportConfig {

    // Probed once, at startup: a missing or mismatched pair leaves the app
    // running and issuing answering 503.
    @Bean
    public PassportKeys passportKeys(PassportProperties properties) {
        return new PassportKeys(properties.signingKey(), properties.publicKey(), properties.retiredKeys(),
                properties.enabled(), properties.allowTestKey());
    }
}
