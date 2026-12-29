package com.handymanhub.shared.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * States the three pilot switches once at startup, so the operator can check
 * after every deploy that the pilot profile is on (docs/runbook.md, Pilot
 * switches check). The properties and defaults are the ones SecurityConfig,
 * AuthController and DataInitializer obey.
 */
@Component
public class PilotSwitchesLog implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PilotSwitchesLog.class);

    private final boolean marketplacePublic;
    private final boolean registrationEnabled;
    private final boolean demoSeed;
    private final Environment environment;

    public PilotSwitchesLog(@Value("${app.marketplace.public:true}") boolean marketplacePublic,
                            @Value("${app.registration.enabled:true}") boolean registrationEnabled,
                            @Value("${app.seed.demo-data:true}") boolean demoSeed,
                            Environment environment) {
        this.marketplacePublic = marketplacePublic;
        this.registrationEnabled = registrationEnabled;
        this.demoSeed = demoSeed;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String[] active = environment.getActiveProfiles();
        String profiles = active.length == 0 ? "default" : String.join(",", active);
        log.info("Pilot switches: marketplace public={}, registration enabled={}, demo seed={} (profiles: {})",
                marketplacePublic, registrationEnabled, demoSeed, profiles);
    }
}
