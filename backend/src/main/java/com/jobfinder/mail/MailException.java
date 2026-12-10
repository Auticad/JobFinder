package com.jobfinder.mail;

/** Invio di un'email non riuscito, con un messaggio leggibile dall'utente. */
public class MailException extends RuntimeException {
    public MailException(String message, Throwable cause) {
        super(message, cause);
    }
}
