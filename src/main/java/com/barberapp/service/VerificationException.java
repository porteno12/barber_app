package com.barberapp.service;

/** The customer's SMS code was not accepted. */
public class VerificationException extends RuntimeException {

    public enum Reason {
        /** The code is wrong and the customer may try again. */
        WRONG_CODE,
        /** The request ran out of time or of tries, or never existed. The customer starts again. */
        GONE,
        /** A new code cannot be sent right now. */
        CANNOT_RESEND
    }

    private final Reason reason;
    private final int attemptsLeft;

    public VerificationException(Reason reason, int attemptsLeft) {
        super("Verification refused: " + reason);
        this.reason = reason;
        this.attemptsLeft = attemptsLeft;
    }

    public Reason reason() {
        return reason;
    }

    public int attemptsLeft() {
        return attemptsLeft;
    }
}
