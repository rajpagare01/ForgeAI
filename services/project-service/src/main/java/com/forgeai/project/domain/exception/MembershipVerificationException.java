package com.forgeai.project.domain.exception;

public class MembershipVerificationException extends DomainException {
    public MembershipVerificationException(String message) {
        super(message);
    }

    public MembershipVerificationException(String message, Throwable cause) {
        super(message);
        if (cause != null) {
            initCause(cause);
        }
    }
}
