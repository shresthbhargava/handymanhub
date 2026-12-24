package com.handymanhub.audit;

// Who did something. Deliberately built from plain values: audit must not depend
// on identity, which calls it.
public record AuditActor(Long userId, String role) {

    public static AuditActor system() {
        return new AuditActor(null, "SYSTEM");
    }
}
