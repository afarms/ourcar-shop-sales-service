package com.ourcar.sales.order.core.valueobject;

import com.ourcar.sales.order.core.exception.BuyerIdentityException;

import java.util.UUID;
import java.util.regex.Pattern;

public record BuyerIdentity(String subject, String email) {
    private static final Pattern UUID_SUBJECT =
            Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    public BuyerIdentity {
        if (subject == null || !UUID_SUBJECT.matcher(subject).matches() || email == null
                || email.length() > 2048 || !email.matches("[^\\s@]+@[^\\s@]+")) {
            throw new BuyerIdentityException();
        }
    }

    public UUID buyerId() {
        return UUID.fromString(subject);
    }

    @Override
    public String toString() {
        return "BuyerIdentity[REDACTED]";
    }
}
