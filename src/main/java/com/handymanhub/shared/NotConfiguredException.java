package com.handymanhub.shared;

// A feature whose settings are missing on this deployment; answered with 503.
public class NotConfiguredException extends RuntimeException {
    public NotConfiguredException(String message) {
        super(message);
    }
}
