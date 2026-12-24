package com.handymanhub.shared;

// Something the request needs is failing and it may work later; answered with 503.
public class ServiceUnavailableException extends RuntimeException {
    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
