package com.ledger.service;

import com.ledger.dto.*;
import com.ledger.exception.EventNotFoundException;
import com.ledger.model.TransactionEvent;
import com.ledger.repository.EventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventService {

    private final EventRepository eventRepository;

    /**
     * Submit a new event. Returns (event, true) if newly created, or (event, false) if duplicate.
     */
    @Transactional
    public SubmitResult submitEvent(EventRequest request) {
        // Idempotency: if the event already exists, return it unchanged
        Optional<TransactionEvent> existing = eventRepository.findById(request.getEventId());
        if (existing.isPresent()) {
            log.info("Duplicate event submission detected for eventId={}", request.getEventId());
            return new SubmitResult(EventResponse.from(existing.get()), false);
        }

        TransactionEvent event = TransactionEvent.builder()
                .eventId(request.getEventId())
                .accountId(request.getAccountId())
                .type(TransactionEvent.EventType.valueOf(request.getType()))
                .amount(request.getAmount())
                .currency(request.getCurrency())
                .eventTimestamp(request.getEventTimestamp())
                .metadata(request.getMetadata())
                .build();

        TransactionEvent saved = eventRepository.save(event);
        log.info("Created event eventId={} accountId={} type={} amount={}",
                saved.getEventId(), saved.getAccountId(), saved.getType(), saved.getAmount());

        return new SubmitResult(EventResponse.from(saved), true);
    }

    /**
     * Retrieve a single event by its ID.
     */
    @Transactional(readOnly = true)
    public EventResponse getEvent(String eventId) {
        return eventRepository.findById(eventId)
                .map(EventResponse::from)
                .orElseThrow(() -> new EventNotFoundException(eventId));
    }

    /**
     * List events for an account ordered chronologically by eventTimestamp.
     * Supports pagination.
     */
    @Transactional(readOnly = true)
    public PagedResponse<EventResponse> getAccountEvents(String accountId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        Page<TransactionEvent> resultPage =
                eventRepository.findByAccountIdOrderByEventTimestampAsc(accountId, pageable);

        return PagedResponse.<EventResponse>builder()
                .content(resultPage.getContent().stream().map(EventResponse::from).toList())
                .page(resultPage.getNumber())
                .size(resultPage.getSize())
                .totalElements(resultPage.getTotalElements())
                .totalPages(resultPage.getTotalPages())
                .first(resultPage.isFirst())
                .last(resultPage.isLast())
                .build();
    }

    /**
     * Get the computed net balance for an account.
     */
    @Transactional(readOnly = true)
    public BalanceResponse getBalance(String accountId) {
        BigDecimal balance = eventRepository.computeBalance(accountId);
        long totalEvents = eventRepository.countByAccountId(accountId);
        long creditCount = eventRepository.countByAccountIdAndType(accountId, TransactionEvent.EventType.CREDIT);
        long debitCount = eventRepository.countByAccountIdAndType(accountId, TransactionEvent.EventType.DEBIT);

        // Determine currency from the most recent event; default to "USD" if no events
        String currency = eventRepository
                .findByAccountIdOrderByEventTimestampAsc(accountId, PageRequest.of(0, 1))
                .getContent()
                .stream()
                .findFirst()
                .map(TransactionEvent::getCurrency)
                .orElse("USD");

        return BalanceResponse.builder()
                .accountId(accountId)
                .balance(balance)
                .currency(currency)
                .totalEvents(totalEvents)
                .creditCount(creditCount)
                .debitCount(debitCount)
                .build();
    }

    /**
     * Simple value object to carry the "is new" flag alongside the response.
     */
    public record SubmitResult(EventResponse event, boolean isNew) {}
}
