package com.selassies.table.exception;

import java.time.LocalDate;
import java.time.LocalTime;

public class SlotUnavailableException extends RuntimeException {
    private final Long tableId;
    private final LocalDate date;
    private final LocalTime time;
    private final int partySize;

    public SlotUnavailableException(Long tableId, LocalDate date, LocalTime time, int partySize) {
        super("Table " + tableId + " is already reserved on " + date + " around " + time);
        this.tableId = tableId;
        this.date = date;
        this.time = time;
        this.partySize = partySize;
    }

    public Long getTableId() { return tableId; }
    public LocalDate getDate() { return date; }
    public LocalTime getTime() { return time; }
    public int getPartySize() { return partySize; }
}