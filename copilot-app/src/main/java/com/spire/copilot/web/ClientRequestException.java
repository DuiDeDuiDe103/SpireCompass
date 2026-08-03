package com.spire.copilot.web;

/** Client-facing request errors, mapped to HTTP 400 with a stable message. */
public class ClientRequestException extends RuntimeException {

    public ClientRequestException(String message) {
        super(message);
    }
}
