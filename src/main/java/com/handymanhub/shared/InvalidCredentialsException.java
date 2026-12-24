package com.handymanhub.shared;

/** A rejected login, answered with 401. The message is shown to the client. */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException(String message) {
        super(message);
    }
}
