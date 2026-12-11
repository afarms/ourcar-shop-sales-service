package com.ourcar.sales.order.core.valueobject;

import com.ourcar.sales.order.core.exception.BuyerIdentityException;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public record BuyerIdentity(String subject, String email) {
    public BuyerIdentity {
        if (subject == null || subject.isBlank() || subject.length() > 255 || email == null
                || email.length() > 2048 || !email.matches("[^\\s@]+@[^\\s@]+")) {
            throw new BuyerIdentityException();
        }
    }

    public UUID buyerId() {
        // Keep one UUID namespace for Sales across all orders and all Cognito subjects.
        return UUID.nameUUIDFromBytes(("ourcar-shop:sales:buyer:" + subject).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public String toString() {
        return "BuyerIdentity[REDACTED]";
    }
}
