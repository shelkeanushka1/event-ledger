/*
package com.ledger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledger.dto.EventRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class EventLedgerIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private EventRequest buildRequest(String eventId, String accountId, String type,
                                      double amount, String timestamp) {
        EventRequest req = new EventRequest();
        req.setEventId(eventId);
        req.setAccountId(accountId);
        req.setType(type);
        req.setAmount(BigDecimal.valueOf(amount));
        req.setCurrency("USD");
        req.setEventTimestamp(Instant.parse(timestamp));
        return req;
    }

    private void postEvent(EventRequest req) throws Exception {
        mvc.perform(post("/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)));
    }

    // =========================================================================
    // 1. IDEMPOTENCY
    // =========================================================================

    @Nested
    @DisplayName("Idempotency")
    class IdempotencyTests {

        @Test
        @DisplayName("First submission of an event returns 201 Created")
        void firstSubmissionReturns201() throws Exception {
            EventRequest req = buildRequest("evt-001", "acct-100", "CREDIT",
                    100.00, "2026-05-01T10:00:00Z");

            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.eventId").value("evt-001"))
                    .andExpect(jsonPath("$.amount").value(100.00));
        }

        @Test
        @DisplayName("Duplicate submission of same eventId returns 200 OK with original event")
        void duplicateSubmissionReturns200() throws Exception {
            EventRequest req = buildRequest("evt-dup", "acct-100", "CREDIT",
                    200.00, "2026-05-01T10:00:00Z");

            // First: 201
            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isCreated());

            // Second: 200 with same event
            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.eventId").value("evt-dup"))
                    .andExpect(jsonPath("$.amount").value(200.00));
        }

        @Test
        @DisplayName("Duplicate submission does NOT alter the account balance")
        void duplicateDoesNotChangeBalance() throws Exception {
            EventRequest req = buildRequest("evt-bal-dup", "acct-200", "CREDIT",
                    500.00, "2026-05-01T10:00:00Z");

            postEvent(req);
            postEvent(req); // duplicate
            postEvent(req); // duplicate again

            mvc.perform(get("/accounts/acct-200/balance"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(500.00))
                    .andExpect(jsonPath("$.totalEvents").value(1));
        }
    }

    // =========================================================================
    // 2. OUT-OF-ORDER TOLERANCE
    // =========================================================================

    @Nested
    @DisplayName("Out-of-Order Tolerance")
    class OutOfOrderTests {

        @Test
        @DisplayName("Events listed in chronological order by eventTimestamp regardless of arrival")
        void eventsListedChronologically() throws Exception {
            String account = "acct-ooo";

            // Submit in REVERSE chronological order
            postEvent(buildRequest("evt-c", account, "CREDIT", 30.00, "2026-05-03T12:00:00Z"));
            postEvent(buildRequest("evt-a", account, "CREDIT", 10.00, "2026-05-01T08:00:00Z"));
            postEvent(buildRequest("evt-b", account, "DEBIT",  20.00, "2026-05-02T09:00:00Z"));

            mvc.perform(get("/events?account=" + account))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].eventId").value("evt-a"))
                    .andExpect(jsonPath("$.content[1].eventId").value("evt-b"))
                    .andExpect(jsonPath("$.content[2].eventId").value("evt-c"));
        }

        @Test
        @DisplayName("Balance is correct regardless of arrival order")
        void balanceCorrectWithOutOfOrderArrival() throws Exception {
            String account = "acct-ooo-bal";

            // Out-of-order arrival: DEBIT arrives before CREDIT
            postEvent(buildRequest("evt-debit-late", account, "DEBIT", 75.00, "2026-04-01T00:00:00Z"));
            postEvent(buildRequest("evt-credit-early", account, "CREDIT", 200.00, "2026-03-01T00:00:00Z"));

            // Net: 200 - 75 = 125
            mvc.perform(get("/accounts/" + account + "/balance"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(125.00));
        }

        @Test
        @DisplayName("Very late arrival of old event still correctly updates ordering")
        void veryLateArrivalMaintainsOrder() throws Exception {
            String account = "acct-late";

            postEvent(buildRequest("evt-2026", account, "CREDIT", 100.00, "2026-06-01T00:00:00Z"));
            postEvent(buildRequest("evt-2024", account, "CREDIT", 50.00, "2024-01-01T00:00:00Z")); // very old

            mvc.perform(get("/events?account=" + account))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].eventId").value("evt-2024"))
                    .andExpect(jsonPath("$.content[1].eventId").value("evt-2026"));
        }
    }

    // =========================================================================
    // 3. BALANCE COMPUTATION
    // =========================================================================

    @Nested
    @DisplayName("Balance Computation")
    class BalanceTests {

        @Test
        @DisplayName("Balance for account with no events is zero")
        void emptyAccountBalanceIsZero() throws Exception {
            mvc.perform(get("/accounts/acct-empty/balance"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(0))
                    .andExpect(jsonPath("$.totalEvents").value(0));
        }

        @Test
        @DisplayName("Pure CREDIT balance equals sum of all credits")
        void pureCreditBalance() throws Exception {
            String account = "acct-credit";
            postEvent(buildRequest("e1", account, "CREDIT", 100.00, "2026-01-01T00:00:00Z"));
            postEvent(buildRequest("e2", account, "CREDIT", 250.50, "2026-01-02T00:00:00Z"));
            postEvent(buildRequest("e3", account, "CREDIT",  49.50, "2026-01-03T00:00:00Z"));

            mvc.perform(get("/accounts/" + account + "/balance"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(400.00))
                    .andExpect(jsonPath("$.creditCount").value(3))
                    .andExpect(jsonPath("$.debitCount").value(0));
        }

        @Test
        @DisplayName("Net balance = CREDIT total minus DEBIT total")
        void netBalanceComputation() throws Exception {
            String account = "acct-mixed";
            postEvent(buildRequest("m1", account, "CREDIT", 1000.00, "2026-01-01T00:00:00Z"));
            postEvent(buildRequest("m2", account, "DEBIT",   300.00, "2026-01-02T00:00:00Z"));
            postEvent(buildRequest("m3", account, "DEBIT",   150.00, "2026-01-03T00:00:00Z"));
            postEvent(buildRequest("m4", account, "CREDIT",  200.00, "2026-01-04T00:00:00Z"));

            // 1000 - 300 - 150 + 200 = 750
            mvc.perform(get("/accounts/" + account + "/balance"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(750.00));
        }

        @Test
        @DisplayName("Negative balance when debits exceed credits")
        void negativeBalance() throws Exception {
            String account = "acct-neg";
            postEvent(buildRequest("n1", account, "CREDIT", 50.00, "2026-01-01T00:00:00Z"));
            postEvent(buildRequest("n2", account, "DEBIT",  200.00, "2026-01-02T00:00:00Z"));

            mvc.perform(get("/accounts/" + account + "/balance"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(-150.00));
        }
    }

    // =========================================================================
    // 4. VALIDATION AND ERROR CASES
    // =========================================================================

    @Nested
    @DisplayName("Validation and Error Cases")
    class ValidationTests {

        @Test
        @DisplayName("Missing eventId returns 400")
        void missingEventIdReturns400() throws Exception {
            EventRequest req = buildRequest(null, "acct-x", "CREDIT", 100.00, "2026-01-01T00:00:00Z");

            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Validation failed"))
                    .andExpect(jsonPath("$.details[*].field", hasItem("eventId")));
        }

        @Test
        @DisplayName("Missing accountId returns 400")
        void missingAccountIdReturns400() throws Exception {
            EventRequest req = buildRequest("evt-x", null, "CREDIT", 100.00, "2026-01-01T00:00:00Z");

            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.details[*].field", hasItem("accountId")));
        }

        @Test
        @DisplayName("Invalid event type returns 400")
        void invalidEventTypeReturns400() throws Exception {
            EventRequest req = buildRequest("evt-x", "acct-x", "TRANSFER", 100.00, "2026-01-01T00:00:00Z");

            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.details[*].message", hasItem("type must be CREDIT or DEBIT")));
        }

        @Test
        @DisplayName("Zero amount returns 400")
        void zeroAmountReturns400() throws Exception {
            EventRequest req = buildRequest("evt-x", "acct-x", "CREDIT", 0.0, "2026-01-01T00:00:00Z");

            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.details[*].field", hasItem("amount")));
        }

        @Test
        @DisplayName("Negative amount returns 400")
        void negativeAmountReturns400() throws Exception {
            EventRequest req = buildRequest("evt-x", "acct-x", "CREDIT", -50.0, "2026-01-01T00:00:00Z");

            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("Missing eventTimestamp returns 400")
        void missingTimestampReturns400() throws Exception {
            EventRequest req = new EventRequest();
            req.setEventId("evt-x");
            req.setAccountId("acct-x");
            req.setType("CREDIT");
            req.setAmount(BigDecimal.TEN);
            req.setCurrency("USD");
            // eventTimestamp intentionally omitted

            mvc.perform(post("/events")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.details[*].field", hasItem("eventTimestamp")));
        }

        @Test
        @DisplayName("Fetching non-existent event returns 404")
        void nonExistentEventReturns404() throws Exception {
            mvc.perform(get("/events/evt-does-not-exist"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404));
        }
    }

    // =========================================================================
    // 5. GET /events/{id}
    // =========================================================================

    @Nested
    @DisplayName("Get Event by ID")
    class GetEventTests {

        @Test
        @DisplayName("Returns event correctly after creation")
        void returnsCreatedEvent() throws Exception {
            EventRequest req = buildRequest("evt-get", "acct-300", "DEBIT",
                    75.00, "2026-02-14T09:30:00Z");
            req.setMetadata(Map.of("source", "mobile-app", "batchId", "B-001"));

            postEvent(req);

            mvc.perform(get("/events/evt-get"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.eventId").value("evt-get"))
                    .andExpect(jsonPath("$.accountId").value("acct-300"))
                    .andExpect(jsonPath("$.type").value("DEBIT"))
                    .andExpect(jsonPath("$.amount").value(75.00))
                    .andExpect(jsonPath("$.metadata.source").value("mobile-app"));
        }
    }

    // =========================================================================
    // 6. PAGINATION
    // =========================================================================

    @Nested
    @DisplayName("Pagination")
    class PaginationTests {

        @Test
        @DisplayName("Pagination metadata is correct")
        void paginationMetadata() throws Exception {
            String account = "acct-page";
            for (int i = 1; i <= 5; i++) {
                postEvent(buildRequest("pg-evt-" + i, account, "CREDIT", i * 10.0,
                        "2026-0" + i + "-01T00:00:00Z"));
            }

            mvc.perform(get("/events?account=" + account + "&page=0&size=2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content", hasSize(2)))
                    .andExpect(jsonPath("$.totalElements").value(5))
                    .andExpect(jsonPath("$.totalPages").value(3))
                    .andExpect(jsonPath("$.first").value(true))
                    .andExpect(jsonPath("$.last").value(false));
        }

        @Test
        @DisplayName("Second page contains correct events")
        void secondPageContent() throws Exception {
            String account = "acct-page2";
            for (int i = 1; i <= 4; i++) {
                postEvent(buildRequest("pg2-evt-" + i, account, "CREDIT", i * 10.0,
                        "2026-0" + i + "-01T00:00:00Z"));
            }

            mvc.perform(get("/events?account=" + account + "&page=1&size=2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].eventId").value("pg2-evt-3"))
                    .andExpect(jsonPath("$.content[1].eventId").value("pg2-evt-4"))
                    .andExpect(jsonPath("$.last").value(true));
        }
    }

    // =========================================================================
    // 7. CONCURRENCY — simultaneous POSTs for same eventId
    // =========================================================================

    @Nested
    @DisplayName("Concurrency")
    class ConcurrencyTests {

        @Test
        @DisplayName("Concurrent duplicate POSTs produce exactly one stored event")
        void concurrentDuplicatesProduceOneEvent() throws Exception {
            EventRequest req = buildRequest("evt-concurrent", "acct-conc", "CREDIT",
                    999.00, "2026-05-01T00:00:00Z");

            int threads = 10;
            CountDownLatch startLatch = new CountDownLatch(1);
            CountDownLatch doneLatch  = new CountDownLatch(threads);
            AtomicInteger created  = new AtomicInteger();
            AtomicInteger duplicate = new AtomicInteger();

            ExecutorService pool = Executors.newFixedThreadPool(threads);
            String body = objectMapper.writeValueAsString(req);

            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    try {
                        startLatch.await();
                        var result = mvc.perform(post("/events")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                                .andReturn();
                        int status = result.getResponse().getStatus();
                        if (status == 201) created.incrementAndGet();
                        else if (status == 200) duplicate.incrementAndGet();
                    } catch (Exception ignored) {
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            startLatch.countDown(); // unleash all threads simultaneously
            doneLatch.await();
            pool.shutdown();

            // Exactly one 201, rest are 200
            assert created.get() == 1 : "Expected exactly 1 created, got: " + created.get();
            assert duplicate.get() == threads - 1 : "Expected " + (threads - 1) + " duplicates";

            // Balance should reflect only one event
            mvc.perform(get("/accounts/acct-conc/balance"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.balance").value(999.00))
                    .andExpect(jsonPath("$.totalEvents").value(1));
        }
    }
}

*/
