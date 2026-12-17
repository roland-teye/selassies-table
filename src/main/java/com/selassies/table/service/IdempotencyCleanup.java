package com.selassies.table.service;

import java.time.Clock;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.selassies.table.config.ReservationProperties;
import com.selassies.table.repository.IdempotencyRepository;

@Component
public class IdempotencyCleanup {

    private final IdempotencyRepository idempotency;
    private final ReservationProperties properties;
    private final Clock clock;

    public IdempotencyCleanup(IdempotencyRepository idempotency, ReservationProperties properties, Clock clock) {
        this.idempotency = idempotency;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedRateString = "${selassies.reservations.idempotency-purge-interval:PT1H}")
    public void removeExpiredKeys() {
        idempotency.deleteCreatedBefore(clock.instant().minus(properties.idempotencyTtl()));
    }
}