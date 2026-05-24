package com.ledger.controller;

import com.ledger.dto.*;
import com.ledger.service.EventService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@Tag(name = "Event Ledger", description = "Financial transaction event management")
public class EventController {

    private final EventService eventService;

    @Value("${app.pagination.default-page-size:20}")
    private int defaultPageSize;

    // ─── POST /events ───────────────────────────────────────────────────────────

    @PostMapping("/events")
    @Operation(
            summary = "Submit a transaction event",
            description = "Idempotent: submitting the same eventId more than once returns the original event.",
            responses = {
                    @ApiResponse(responseCode = "201", description = "Event created"),
                    @ApiResponse(responseCode = "200", description = "Duplicate — original event returned"),
                    @ApiResponse(responseCode = "400", description = "Validation error")
            }
    )
    public ResponseEntity<EventResponse> submitEvent(@Valid @RequestBody EventRequest request) {
        EventService.SubmitResult result = eventService.submitEvent(request);
        HttpStatus status = result.isNew() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.event());
    }

    // ─── GET /events/{id} ───────────────────────────────────────────────────────

    @GetMapping("/events/{id}")
    @Operation(
            summary = "Retrieve a single event by ID",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Event found"),
                    @ApiResponse(responseCode = "404", description = "Event not found")
            }
    )
    public ResponseEntity<EventResponse> getEvent(
            @Parameter(description = "Event ID") @PathVariable String id) {
        return ResponseEntity.ok(eventService.getEvent(id));
    }

    // ─── GET /events?account={accountId} ────────────────────────────────────────

    @GetMapping("/events")
    @Operation(
            summary = "List events for an account",
            description = "Returns events ordered chronologically by eventTimestamp. Supports pagination.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Paginated event list")
            }
    )
    public ResponseEntity<PagedResponse<EventResponse>> getAccountEvents(
            @Parameter(description = "Account ID", required = true)
            @RequestParam String account,

            @Parameter(description = "Page number (0-based)")
            @RequestParam(defaultValue = "0") int page,

            @Parameter(description = "Page size")
            @RequestParam(required = false) Integer size) {

        int pageSize = (size != null) ? size : defaultPageSize;
        return ResponseEntity.ok(eventService.getAccountEvents(account, page, pageSize));
    }

    // ─── GET /accounts/{accountId}/balance ──────────────────────────────────────

    @GetMapping("/accounts/{accountId}/balance")
    @Operation(
            summary = "Get current balance for an account",
            description = "Balance = sum(CREDIT amounts) - sum(DEBIT amounts).",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Balance computed")
            }
    )
    public ResponseEntity<BalanceResponse> getBalance(
            @Parameter(description = "Account ID") @PathVariable String accountId) {
        return ResponseEntity.ok(eventService.getBalance(accountId));
    }
}

