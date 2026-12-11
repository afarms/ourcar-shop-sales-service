package com.ourcar.sales.order.infrastructure.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourcar.sales.order.core.enums.CancelReason;
import com.ourcar.sales.order.core.event.SalesEvent;
import com.ourcar.sales.order.core.usecase.inputport.SalesCommand;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
public class SalesEnvelopeCodec {
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,17}\\.[0-9]{2}");
    private static final Pattern UTC_TIMESTAMP = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]+)?(?:Z|\\+00:00)");
    private final ObjectMapper json;

    public SalesEnvelopeCodec(ObjectMapper json) {
        this.json = json;
    }

    public SalesCommand read(String body) {
        try {
            var root = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(body);
            if (root == null || !root.isObject() || positiveLong(root, "schemaVersion") != 1
                    || !"ourcar-shop-orchestrator".equals(string(root, "source"))) {
                throw invalid();
            }
            var timestamp = string(root, "timestamp");
            if (!UTC_TIMESTAMP.matcher(timestamp).matches()
                    || !OffsetDateTime.parse(timestamp).getOffset().equals(ZoneOffset.UTC)) {
                throw invalid();
            }
            var payload = root.path("payload");
            if (!payload.isObject()) {
                throw invalid();
            }
            SalesCommand.Decision decision = switch (string(root, "commandType")) {
                case "UpdateOrderStatus" -> new SalesCommand.Reserve(amount(payload, "RESERVED"));
                case "CompleteOrder" -> new SalesCommand.Complete(amount(payload, "WAITING_PICKUP"),
                        uuid(payload, "inventoryConfirmationMessageId"));
                case "CancelOrder" -> new SalesCommand.Cancel(CancelReason.valueOf(string(payload, "reason")));
                default -> throw invalid();
            };
            return new SalesCommand(uuid(root, "messageId"), uuid(root, "sagaId"), uuid(root, "correlationId"),
                    uuid(payload, "orderId"), positiveLong(root, "sagaVersion"), decision);
        } catch (JsonProcessingException | DateTimeParseException | IllegalArgumentException exception) {
            throw invalid();
        }
    }

    public String write(SalesEvent event) {
        var root = json.createObjectNode().put("schemaVersion", 1)
                .put("messageId", event.messageId().toString()).put("sagaId", event.sagaId().toString())
                .put("correlationId", event.correlationId().toString()).put("source", "ourcar-shop-sales-service")
                .put("timestamp", event.timestamp().toString());
        if (event.sagaVersion() != null) {
            root.put("sagaVersion", event.sagaVersion());
        }
        var payload = root.putObject("payload").put("orderId", event.orderId().toString());
        switch (event.payload()) {
            case SalesEvent.Created created -> {
                root.put("commandType", "CreateOrderSaga");
                payload.put("buyerId", created.buyerId().toString())
                        .put("vehicleUnitId", created.vehicleUnitId().toString()).put("buyerEmail", created.buyerEmail());
            }
            case SalesEvent.CancellationRequested cancel -> {
                root.put("commandType", "CancelOrderSaga");
                payload.put("buyerId", cancel.buyerId().toString()).put("vehicleUnitId", cancel.vehicleUnitId().toString())
                        .put("requestedAt", cancel.requestedAt().toString());
            }
            case SalesEvent.PickedUp pickup -> {
                root.put("commandType", "OrderPickedUp");
                payload.put("pickedUpAt", pickup.pickedUpAt().toString());
            }
            case SalesEvent.ActionApplied applied -> {
                root.put("commandType", "SagaActionApplied");
                payload.put("appliedMessageId", applied.appliedMessageId().toString())
                        .put("action", applied.action().name()).put("result", applied.result().name());
            }
        }
        return root.toString();
    }

    private BigDecimal amount(JsonNode payload, String expectedStatus) {
        var amount = string(payload, "amount");
        if (!expectedStatus.equals(string(payload, "status")) || !"BRL".equals(string(payload, "currency"))
                || !AMOUNT.matcher(amount).matches()) {
            throw invalid();
        }
        var value = new BigDecimal(amount);
        if (value.signum() <= 0) {
            throw invalid();
        }
        return value;
    }

    private long positiveLong(JsonNode object, String field) {
        var value = object.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) {
            throw invalid();
        }
        return value.longValue();
    }

    private UUID uuid(JsonNode object, String field) {
        var text = string(object, field);
        var uuid = UUID.fromString(text);
        if (!uuid.toString().equalsIgnoreCase(text)) {
            throw invalid();
        }
        return uuid;
    }

    private String string(JsonNode object, String field) {
        var value = object.path(field);
        if (!value.isTextual() || value.textValue().isBlank()) {
            throw invalid();
        }
        return value.textValue();
    }

    private IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid Sales command envelope.");
    }
}
