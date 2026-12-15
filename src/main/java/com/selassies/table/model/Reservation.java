package com.selassies.table.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

public class Reservation {
    private final Long id;
    private final Long tableId;
    private final LocalDate date;
    private final LocalTime time;
    private final int partySize;
    private final String guestName;
    private final String phone;
    private final ReservationStatus status;
    private final Instant createdAt;

    // Existing constructor, kept so current callers (v1 service, seed data) compile unchanged.
    public Reservation(Long id, Long tableId, LocalDate date, LocalTime time,
                       int partySize, String guestName, String phone) {
        this(id, tableId, date, time, partySize, guestName, phone, ReservationStatus.CONFIRMED, null);
    }

    public Reservation(Long id, Long tableId, LocalDate date, LocalTime time,
                       int partySize, String guestName, String phone,
                       ReservationStatus status, Instant createdAt) {
        this.id = id;
        this.tableId = tableId;
        this.date = date;
        this.time = time;
        this.partySize = partySize;
        this.guestName = guestName;
        this.phone = phone;
        this.status = status != null ? status : ReservationStatus.CONFIRMED;
        this.createdAt = createdAt != null ? createdAt : Instant.now();
    }

    public Reservation withId(Long newId) {
        return new Reservation(newId, tableId, date, time, partySize, guestName, phone, status, createdAt);
    }

    public Reservation cancelled() {
        return new Reservation(id, tableId, date, time, partySize, guestName, phone,
                ReservationStatus.CANCELLED, createdAt);
    }

    public boolean isActive() { return status == ReservationStatus.CONFIRMED; }

    public Long getId() { return id; }
    public Long getTableId() { return tableId; }
    public LocalDate getDate() { return date; }
    public LocalTime getTime() { return time; }
    public int getPartySize() { return partySize; }
    public String getGuestName() { return guestName; }
    public String getPhone() { return phone; }
    public ReservationStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
