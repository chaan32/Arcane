package com.arcane.Arcane.common.Exception.Fail;

public class TooManyRequestFail extends RuntimeException {
    private final Long retryAfterSeconds;
    private final boolean alternateCredentialAllowed;

    public TooManyRequestFail(String message) {
        this(message, null);
    }

    public TooManyRequestFail(String message, Long retryAfterSeconds) {
        this(message, retryAfterSeconds, false);
    }

    public TooManyRequestFail(String message, Long retryAfterSeconds, boolean alternateCredentialAllowed) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
        this.alternateCredentialAllowed = alternateCredentialAllowed;
    }

    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public boolean allowsAlternateCredential() {
        return alternateCredentialAllowed;
    }
}
