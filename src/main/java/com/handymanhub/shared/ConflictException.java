package com.handymanhub.shared;

// The request clashes with the current state; answered with 409.
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
