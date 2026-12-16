package com.selassies.table.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

public class Reservation {
    private final Long id;
    private final Long tableId;
    private final LocalDate date;
    private final LocalTime time;
    private final LocalDateTime endsAt;
    private final int partySize;
    private final String guestName;
    private final String phone;
    private final ReservationStatus status;
    private final Instant createdAt;

    public Reservation(Long id, Long tableId, LocalDate date, LocalTime time, LocalDateTime endsAt,
                       int partySize, String guestName, String phone,
                       ReservationStatus status, Instant createdAt) {
        this.id = id;
        this.tableId = tableId;
        this.date = date;
        this.time = time;
        this.endsAt = Objects.requireNonNull(endsAt, "endsAt");
        this.partySize = partySize;
        this.guestName = guestName;
        this.phone = phone;
        this.status = status != null ? status : ReservationStatus.CONFIRMED;
        this.createdAt = createdAt != null ? createdAt : Instant.now();
    }

    public Reservation withId(Long newId) {
        return new Reservation(newId, tableId, date, time, endsAt, partySize, guestName, phone, status, createdAt);
    }

    public Reservation cancelled() {
        return new Reservation(id, tableId, date, time, endsAt, partySize, guestName, phone,
                ReservationStatus.CANCELLED, createdAt);
    }

    public boolean isActive() { return status == ReservationStatus.CONFIRMED; }

    public LocalDateTime startsAt() { return date.atTime(time); }

    public Long getId() { return id; }
    public Long getTableId() { return tableId; }
    public LocalDate getDate() { return date; }
    public LocalTime getTime() { return time; }
    public LocalDateTime getEndsAt() { return endsAt; }
    public int getPartySize() { return partySize; }
    public String getGuestName() { return guestName; }
    public String getPhone() { return phone; }
    public ReservationStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}