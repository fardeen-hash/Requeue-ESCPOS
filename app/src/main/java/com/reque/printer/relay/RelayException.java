package com.reque.printer.relay;

/** A user-readable failure from the server or network. */
public class RelayException extends Exception {
    public final boolean needsSignIn;

    public RelayException(String message, boolean needsSignIn) {
        super(message);
        this.needsSignIn = needsSignIn;
    }
}
