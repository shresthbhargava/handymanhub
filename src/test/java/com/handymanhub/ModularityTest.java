package com.handymanhub;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Each direct sub-package of com.handymanhub is a module. A module may use only
// the types in another module's root package (its API), and modules may not
// depend on each other in a cycle. verify() fails the build otherwise.
class ModularityTest {

    static final ApplicationModules modules = ApplicationModules.of(HandymanHubApplication.class);

    @Test
    void modulesAreTheOnesTheDesignNames() {
        Set<String> names = modules.stream().map(ApplicationModule::getName).collect(Collectors.toSet());
        assertEquals(Set.of("shared", "identity", "marketplace", "catalogue", "audit", "evidence", "assessment", "scoring", "pilot", "passport"), names);
    }

    @Test
    void moduleBoundariesHold() {
        modules.verify();
    }

    // Writes PlantUML diagrams of the modules to target/spring-modulith-docs.
    @Test
    void writeModuleDiagrams() {
        new Documenter(modules).writeModulesAsPlantUml().writeIndividualModulesAsPlantUml();
    }
}
