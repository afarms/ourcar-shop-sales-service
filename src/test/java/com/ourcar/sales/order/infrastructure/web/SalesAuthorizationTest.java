package com.ourcar.sales.order.infrastructure.web;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.ourcar.sales.order.infrastructure.configuration.SalesSecurityConfiguration;
import com.ourcar.sales.order.interfaceadapter.controller.OrderController;
import com.ourcar.sales.order.interfaceadapter.dto.OrderData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(OrderRestController.class)
@Import(SalesSecurityConfiguration.class)
@ActiveProfiles("local")
@TestPropertySource(properties = "sales.local.jwt-secret=local-sales-test-secret-thirty-two-bytes")
class SalesAuthorizationTest {
    private static final String SECRET = "local-sales-test-secret-thirty-two-bytes";
    private static final String ORDERS = "/api/v1/orders";
    private static final String EMAIL = "buyer@example.com";
    private static final UUID UNIT = UUID.fromString("50000000-0000-4000-8000-000000000005");
    private static final UUID ID = UUID.fromString("40000000-0000-4000-8000-000000000004");

    @Autowired MockMvc mvc;
    @MockitoBean OrderController orders;

    @Test
    void createsFromAccessTokenAndRejectsBuyerEmailInRequestBody() throws Exception {
        //arrange
        var buyer = bearer("CUSTOMER", "access", true, "ourcar-register-local", SECRET);
        when(orders.create("60000000-0000-0000-0000-000000000006", EMAIL, "key", UNIT)).thenReturn(order("PENDING"));
        var body = "{\"vehicleUnitId\":\"%s\"}".formatted(UNIT);
        var forgedBody = "{\"vehicleUnitId\":\"%s\",\"buyerEmail\":\"forged@example.com\"}".formatted(UNIT);

        //act
        var accepted = mvc.perform(post(ORDERS).header(HttpHeaders.AUTHORIZATION, buyer)
                .header("Idempotency-Key", "key").contentType(APPLICATION_JSON).content(body));
        var rejected = mvc.perform(post(ORDERS).header(HttpHeaders.AUTHORIZATION, buyer)
                .header("Idempotency-Key", "forged").contentType(APPLICATION_JSON).content(forgedBody));

        //assert
        accepted.andExpect(status().isCreated()).andExpect(header().string("Location", ORDERS + "/" + ID));
        rejected.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ORDER_REQUEST"));

        //verify
        verify(orders).create("60000000-0000-0000-0000-000000000006", EMAIL, "key", UNIT);
        verifyNoMoreInteractions(orders);
    }

    @Test
    void rejectsMissingEmailWrongAudienceAndWrongSignature() throws Exception {
        //arrange
        var missingEmail = bearer("CUSTOMER", "access", false, "ourcar-register-local", SECRET);
        var wrongAudience = bearer("CUSTOMER", "access", true, "other-client", SECRET);
        var wrongSignature = bearer("CUSTOMER", "access", true, "ourcar-register-local", "different-unsigned-example-key-32-bytes");
        var body = "{\"vehicleUnitId\":\"%s\"}".formatted(UNIT);

        //act
        var rejectedEmail = mvc.perform(post(ORDERS).header(HttpHeaders.AUTHORIZATION, missingEmail)
                .header("Idempotency-Key", "key").contentType(APPLICATION_JSON).content(body));
        var rejectedAudience = mvc.perform(post(ORDERS).header(HttpHeaders.AUTHORIZATION, wrongAudience)
                .header("Idempotency-Key", "key").contentType(APPLICATION_JSON).content(body));
        var rejectedSignature = mvc.perform(post(ORDERS).header(HttpHeaders.AUTHORIZATION, wrongSignature)
                .header("Idempotency-Key", "key").contentType(APPLICATION_JSON).content(body));

        //assert
        rejectedEmail.andExpect(status().isForbidden());
        rejectedAudience.andExpect(status().isUnauthorized());
        rejectedSignature.andExpect(status().isUnauthorized());

        //verify
        verifyNoInteractions(orders);
    }

    @Test
    void onlyAdminWithAccessTokenMayPickUp() throws Exception {
        //arrange
        var customer = bearer("CUSTOMER", "access", false, "ourcar-register-local", SECRET);
        var admin = bearer("ADMIN", "access", false, "ourcar-register-local", SECRET);
        var adminId = bearer("ADMIN", "id", true, "ourcar-register-local", SECRET);
        var path = ORDERS + "/" + ID + "/pickup";
        when(orders.pickUp(ID)).thenReturn(order("REMOVED"));

        //act
        var anonymous = mvc.perform(patch(path));
        var denied = mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, customer));
        var wrongType = mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, adminId));
        var allowed = mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, admin));

        //assert
        anonymous.andExpect(status().isUnauthorized());
        denied.andExpect(status().isForbidden());
        wrongType.andExpect(status().isUnauthorized());
        allowed.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REMOVED"));

        //verify
        verify(orders).pickUp(ID);
        verifyNoMoreInteractions(orders);
    }

    private OrderData order(String status) {
        return new OrderData(ID, UNIT, status, null, null, Instant.EPOCH, null, null, null);
    }

    private String bearer(String group, String use, boolean includeEmail, String client, String secret) {
        var claims = JwtClaimsSet.builder().issuer("http://localhost/ourcar-register-local").subject("60000000-0000-0000-0000-000000000006")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120))
                .claim("token_use", use).claim("roles", List.of(group));
        claims.audience(List.of(client)).claim("client_id", client);
        if (includeEmail) {
            claims.claim("email", EMAIL);
        }
        var encoder = new NimbusJwtEncoder(new ImmutableSecret<>(secret.getBytes(StandardCharsets.UTF_8)));
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                claims.build())).getTokenValue();
    }
}
