package com.arcane.worker.exception.fail;

public class RiotApiRateLimitException extends RuntimeException {
    private final long retryAfterSeconds;

    private final boolean alternateCredentialAllowed;

    public RiotApiRateLimitException(String message, long retryAfterSeconds, boolean alternateCredentialAllowed) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
        this.alternateCredentialAllowed = alternateCredentialAllowed;
    }

    public boolean allowsAlternateCredential() {
        return alternateCredentialAllowed;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
