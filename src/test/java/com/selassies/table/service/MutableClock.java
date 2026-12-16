package com.selassies.table.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Test clock that stays still until a test moves it. */
class MutableClock extends Clock {

    private volatile Instant now;

    MutableClock(Instant start) { this.now = start; }

    void advance(Duration by) { now = now.plus(by); }

    @Override public Instant instant() { return now; }
    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
}