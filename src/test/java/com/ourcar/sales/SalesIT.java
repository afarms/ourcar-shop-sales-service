package com.ourcar.sales;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourcar.sales.order.infrastructure.messaging.SalesCommandHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Testcontainers
class SalesIT {
    private static final String ORDERS = "/api/v1/orders";
    private static final String EMAIL = "buyer@example.com";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("ourcar_shop_sales_db");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired SalesCommandHandler handler;

    @BeforeEach
    void clearTables() {
        //arrange
        jdbc.update("TRUNCATE sales_inbox, sales_outbox, order_idempotency, orders");
    }

    @Test
    void concurrentCreationReplaysTheOriginalResponseEvenAfterTheOrderChanges() throws Exception {
        //arrange
        var unit = UUID.randomUUID();

        //act
        var requests = concurrently(() -> create("same", unit, buyer("60000000-0000-0000-0000-000000000006")),
                () -> create("same", unit, buyer("60000000-0000-0000-0000-000000000006")));
        var original = response(requests.getFirst());
        var created = events("CreateOrderSaga").getFirst();
        handler.handle(command(created, "UpdateOrderStatus", 1));
        var replay = create("same", unit, buyer("60000000-0000-0000-0000-000000000006"));
        var conflict = create("same", UUID.randomUUID(), buyer("60000000-0000-0000-0000-000000000006"));
        var independent = create("same", unit, buyer("60000000-0000-0000-0000-000000000007"));

        //assert
        requests.getFirst().andExpect(status().isCreated());
        requests.getLast().andExpect(status().isCreated());
        assertThat(response(requests.getLast())).isEqualTo(original);
        replay.andExpect(status().isCreated()).andExpect(header().string("Location", ORDERS + "/" + id(original)));
        assertThat(response(replay)).isEqualTo(original);
        assertThat(original.path("status").asText()).isEqualTo("PENDING");
        conflict.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        independent.andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Long.class)).isEqualTo(2);
        assertThat(events("CreateOrderSaga")).hasSize(2);
        assertThat(created.at("/payload/buyerEmail").asText()).isEqualTo(EMAIL);
        assertThat(created.has("sagaVersion")).isFalse();
        assertThat(created.at("/payload").has("buyerSub")).isFalse();
        assertThat(original.has("buyerEmail")).isFalse();
        assertThat(jdbc.queryForObject("SELECT buyer_sub FROM orders WHERE id = ?", String.class,
                UUID.fromString(id(original)))).isEqualTo("60000000-0000-0000-0000-000000000006");
    }

    @Test
    void onlyOwnerOrAdminCanReadOrCancelAndPendingCancellationBlocksPickup() throws Exception {
        //arrange
        var order = createOrder();
        var id = order.at("/payload/orderId").asText();

        //act
        var owner = mvc.perform(get(ORDERS + "/" + id).with(buyer("60000000-0000-0000-0000-000000000006")));
        var stranger = mvc.perform(get(ORDERS + "/" + id).with(buyer("60000000-0000-0000-0000-000000000007")));
        var deniedCancel = cancel(id, buyer("60000000-0000-0000-0000-000000000007"));
        var adminGet = mvc.perform(get(ORDERS + "/" + id).with(admin()));
        var earlyPickup = pickup(id, admin());
        handler.handle(command(order, "CompleteOrder", 2));
        var customerPickup = pickup(id, buyer("60000000-0000-0000-0000-000000000006"));
        var accepted = cancel(id, buyer("60000000-0000-0000-0000-000000000006"));
        var repeated = cancel(id, admin());
        var blockedPickup = pickup(id, admin());
        handler.handle(command(order, "CancelOrder", 3));
        var completedCancel = cancel(id, buyer("60000000-0000-0000-0000-000000000006"));

        //assert
        owner.andExpect(status().isOk());
        stranger.andExpect(status().isNotFound());
        deniedCancel.andExpect(status().isNotFound());
        adminGet.andExpect(status().isOk());
        earlyPickup.andExpect(status().isConflict());
        customerPickup.andExpect(status().isForbidden());
        accepted.andExpect(status().isAccepted()).andExpect(jsonPath("$.cancelRequestedAt").exists());
        repeated.andExpect(status().isAccepted());
        blockedPickup.andExpect(status().isConflict());
        completedCancel.andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("CANCELED"));
        var cancellation = events("CancelOrderSaga").getFirst();
        assertThat(events("CancelOrderSaga")).hasSize(1);
        assertThat(cancellation.path("sagaId")).isEqualTo(order.path("sagaId"));
        assertThat(cancellation.at("/payload/buyerId")).isEqualTo(order.at("/payload/buyerId"));
        assertThat(cancellation.at("/payload").has("buyerEmail")).isFalse();
        assertThat(events("OrderPickedUp")).isEmpty();
    }

    @Test
    void cancellationAndPickupHaveExactlyOneWinner() throws Exception {
        //arrange
        var order = createOrder();
        var id = order.at("/payload/orderId").asText();
        handler.handle(command(order, "CompleteOrder", 2));

        //act
        var results = concurrently(() -> cancel(id, buyer("60000000-0000-0000-0000-000000000006")), () -> pickup(id, admin()));

        //assert
        int cancelStatus = results.getFirst().andReturn().getResponse().getStatus();
        int pickupStatus = results.getLast().andReturn().getResponse().getStatus();
        assertThat(List.of(cancelStatus, pickupStatus)).isIn(List.of(202, 409), List.of(409, 200));
        assertThat(events("CancelOrderSaga").size() + events("OrderPickedUp").size()).isEqualTo(1);
        if (pickupStatus == 200) {
            results.getLast().andExpect(jsonPath("$.status").value("REMOVED"));
            assertThat(events("OrderPickedUp").getFirst().at("/payload/pickedUpAt").isTextual()).isTrue();
        }
    }

    @Test
    void duplicateCommandsAndStaleDecisionsCannotRegressTheOrder() throws Exception {
        //arrange
        var order = createOrder();
        var id = order.at("/payload/orderId").asText();
        var complete = command(order, "CompleteOrder", 3);
        var cancel = command(order, "CancelOrder", 4);
        var reserve = command(order, "UpdateOrderStatus", 2);

        //act
        concurrently(() -> apply(complete), () -> apply(complete));
        handler.handle(reserve);
        handler.handle(reserve);
        var ready = mvc.perform(get(ORDERS + "/" + id).with(admin()));
        handler.handle(cancel);
        handler.handle(cancel);
        var canceled = mvc.perform(get(ORDERS + "/" + id).with(admin()));
        var acknowledgements = events("SagaActionApplied");

        //assert
        ready.andExpect(jsonPath("$.status").value("WAITING_PICKUP")).andExpect(jsonPath("$.amount").value(125.0));
        canceled.andExpect(jsonPath("$.status").value("CANCELED"));
        assertThat(acknowledgements).hasSize(2);
        assertThat(acknowledgements).extracting(ack -> ack.at("/payload/action").asText())
                .containsExactlyInAnyOrder("CompleteOrder", "CancelOrder");
        var completeAck = acknowledgements.stream()
                .filter(ack -> ack.at("/payload/action").asText().equals("CompleteOrder")).findFirst().orElseThrow();
        assertThat(completeAck.path("sagaVersion").asLong()).isEqualTo(3);
        assertThat(completeAck.at("/payload/appliedMessageId")).isEqualTo(json.readTree(complete).path("messageId"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales_inbox", Long.class)).isEqualTo(3);
    }

    @Test
    void invalidSagaBindingRollsBackTheInboxAndLeavesTheOrderUnchanged() throws Exception {
        //arrange
        var order = createOrder();
        var invalid = command(order, "CancelOrder", 2)
                .replace(order.path("correlationId").asText(), UUID.randomUUID().toString());

        //act
        var error = catchThrowable(() -> handler.handle(invalid));
        var persisted = mvc.perform(get(ORDERS + "/" + order.at("/payload/orderId").asText()).with(admin()));

        //assert
        assertThat(error).isInstanceOf(IllegalArgumentException.class);
        persisted.andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales_inbox", Long.class)).isZero();
        assertThat(events("SagaActionApplied")).isEmpty();
    }

    private JsonNode createOrder() throws Exception {
        create("create", UUID.randomUUID(), buyer("60000000-0000-0000-0000-000000000006")).andExpect(status().isCreated());
        return events("CreateOrderSaga").getFirst();
    }

    private ResultActions create(String key, UUID unit, RequestPostProcessor actor) throws Exception {
        return mvc.perform(post(ORDERS).with(actor).header("Idempotency-Key", key).contentType(APPLICATION_JSON)
                .content(json.createObjectNode().put("vehicleUnitId", unit.toString()).toString()));
    }

    private ResultActions cancel(String id, RequestPostProcessor actor) throws Exception {
        return mvc.perform(post(ORDERS + "/" + id + "/cancel").with(actor));
    }

    private ResultActions pickup(String id, RequestPostProcessor actor) throws Exception {
        return mvc.perform(patch(ORDERS + "/" + id + "/pickup").with(actor));
    }

    private JsonNode response(ResultActions action) throws Exception {
        return json.readTree(action.andReturn().getResponse().getContentAsString());
    }

    private String id(JsonNode order) {
        return order.path("id").asText();
    }

    private List<JsonNode> events(String type) {
        return jdbc.queryForList("SELECT body FROM sales_outbox WHERE body::jsonb ->> 'commandType' = ?", String.class, type)
                .stream().map(body -> {
                    try {
                        return json.readTree(body);
                    } catch (Exception error) {
                        throw new AssertionError(error);
                    }
                }).toList();
    }

    private String command(JsonNode original, String type, long version) {
        var root = json.createObjectNode().put("schemaVersion", 1).put("messageId", UUID.randomUUID().toString())
                .put("sagaId", original.path("sagaId").asText()).put("correlationId", original.path("correlationId").asText())
                .put("timestamp", "2026-12-09T15:00:00Z").put("source", "ourcar-shop-orchestrator")
                .put("commandType", type).put("sagaVersion", version);
        var payload = root.putObject("payload").put("orderId", original.at("/payload/orderId").asText());
        switch (type) {
            case "CompleteOrder" -> payload.put("status", "WAITING_PICKUP").put("currency", "BRL").put("amount", "125.00")
                    .put("inventoryConfirmationMessageId", UUID.randomUUID().toString());
            case "UpdateOrderStatus" -> payload.put("status", "RESERVED").put("currency", "BRL").put("amount", "125.00");
            case "CancelOrder" -> payload.put("reason", "CUSTOMER_CANCELED");
            default -> throw new AssertionError(type);
        }
        return root.toString();
    }

    private boolean apply(String command) {
        handler.handle(command);
        return true;
    }

    private RequestPostProcessor buyer(String subject) {
        return jwt().jwt(token -> token.subject(subject).claim("email", EMAIL))
                .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"), new SimpleGrantedAuthority("OURCAR_ACCESS_TOKEN"));
    }

    private RequestPostProcessor admin() {
        return jwt().jwt(token -> token.subject("admin"))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("OURCAR_ACCESS_TOKEN"));
    }

    private <T> List<T> concurrently(Callable<T> first, Callable<T> second) throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one = executor.submit(() -> { start.await(10, TimeUnit.SECONDS); return first.call(); });
            var two = executor.submit(() -> { start.await(10, TimeUnit.SECONDS); return second.call(); });
            return List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
        }
    }
}
