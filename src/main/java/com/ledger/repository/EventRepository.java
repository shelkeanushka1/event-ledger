package com.ledger.repository;

import com.ledger.model.TransactionEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Optional;

@Repository
public interface EventRepository extends JpaRepository<TransactionEvent, String> {

    /**
     * Find events for an account ordered chronologically by eventTimestamp.
     */
    Page<TransactionEvent> findByAccountIdOrderByEventTimestampAsc(String accountId, Pageable pageable);

    /**
     * Compute net balance: sum of CREDITs minus sum of DEBITs for an account.
     */
    @Query("""
        SELECT
            COALESCE(SUM(CASE WHEN e.type = 'CREDIT' THEN e.amount ELSE -e.amount END), 0)
        FROM TransactionEvent e
        WHERE e.accountId = :accountId
    """)
    BigDecimal computeBalance(@Param("accountId") String accountId);

    /**
     * Count total events for an account.
     */
    long countByAccountId(String accountId);

    /**
     * Count events by account and type.
     */
    long countByAccountIdAndType(String accountId, TransactionEvent.EventType type);

    /**
     * Check if an event with the given ID already exists.
     */
    boolean existsByEventId(String eventId);
}
