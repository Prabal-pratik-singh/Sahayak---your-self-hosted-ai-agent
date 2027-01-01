package com.sahayak.agent;

/**
 * The engine failed AFTER it had already sent, posted or saved something.
 * Whoever catches this must not run the same work again; the message says what
 * was done.
 */
public class PartlyDoneException extends RuntimeException {

    public PartlyDoneException(String whatWasDone, Throwable cause) {
        super(whatWasDone, cause);
    }
}
