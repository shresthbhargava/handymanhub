package com.handymanhub.shared.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

// After every deploy the operator reads one startup line to see that the pilot's
// protections are on (docs/runbook.md, Pilot switches check). The line must
// name the same properties, with the same defaults, as the code that obeys them
// (SecurityConfig, AuthController, DataInitializer, PassportController,
// BookingEvidence).
@ExtendWith(OutputCaptureExtension.class)
class PilotSwitchesLogTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(PilotSwitchesLog.class);

    @Test
    void thePilotProfileLogsEverySwitchOff(CapturedOutput output) {
        context.withPropertyValues("app.marketplace.public=false", "app.registration.enabled=false",
                        "app.seed.demo-data=false", "app.passport.enabled=false",
                        "app.booking-evidence.enabled=false",
                        "spring.profiles.active=vm,pilot")
                .run(ctx -> run(ctx.getBean(ApplicationRunner.class)));

        assertThat(lines(output, "Pilot switches")).containsExactly(
                "Pilot switches: marketplace public=false, registration enabled=false, demo seed=false,"
                        + " passport enabled=false, booking evidence enabled=false (profiles: vm,pilot)");
    }

    // The defaults are open, as in the code that obeys the switches.
    @Test
    void withNothingSetEverySwitchIsOn(CapturedOutput output) {
        context.run(ctx -> run(ctx.getBean(ApplicationRunner.class)));

        assertThat(lines(output, "Pilot switches")).containsExactly(
                "Pilot switches: marketplace public=true, registration enabled=true, demo seed=true,"
                        + " passport enabled=true, booking evidence enabled=true (profiles: default)");
    }

    @Test
    void itIsOneInfoLine(CapturedOutput output) {
        context.withPropertyValues("app.registration.enabled=false")
                .run(ctx -> run(ctx.getBean(ApplicationRunner.class)));

        assertThat(output.getOut().lines().filter(l -> l.contains("Pilot switches")))
                .singleElement().asString().contains(" INFO ").contains("registration enabled=false");
    }

    // The operator compares the line with the one the docs give: they must match
    // what the pilot profile logs.
    @Test
    void theDocsGiveThePilotLine(CapturedOutput output) throws java.io.IOException {
        context.withPropertyValues("app.marketplace.public=false", "app.registration.enabled=false",
                        "app.seed.demo-data=false", "app.passport.enabled=false",
                        "app.booking-evidence.enabled=false",
                        "spring.profiles.active=vm,pilot")
                .run(ctx -> run(ctx.getBean(ApplicationRunner.class)));
        String line = lines(output, "Pilot switches").get(0);

        String runbook = java.nio.file.Files.readString(java.nio.file.Path.of("docs/runbook.md"));
        assertThat(runbook).contains("It must read `" + line + "`");
        String tail = line.substring("Pilot switches: ".length());
        for (String doc : java.util.List.of("docs/deploy-home.md", "docs/deploy-oracle.md")) {
            assertThat(java.nio.file.Files.readString(java.nio.file.Path.of(doc))).as(doc).contains("# " + tail);
        }
    }

    private static void run(ApplicationRunner runner) throws Exception {
        runner.run(new DefaultApplicationArguments());
    }

    private static java.util.List<String> lines(CapturedOutput output, String marker) {
        return output.getOut().lines()
                .filter(l -> l.contains(marker))
                .map(l -> l.substring(l.indexOf(marker)))
                .toList();
    }
}
