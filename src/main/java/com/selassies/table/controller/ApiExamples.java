package com.selassies.table.controller;

final class ApiExamples {

    private ApiExamples() {}

    static final String BAD_REQUEST = """
            {"timestamp":"2026-12-16T10:15:30Z","status":400,"error":"Bad Request",
             "message":"Invalid request","fields":{"Idempotency-Key":"must be a UUID"}}""";

    static final String NOT_FOUND = """
            {"timestamp":"2026-12-16T10:15:30Z","status":404,"error":"Not Found",
             "message":"Reservation 42 not found","fields":{}}""";

    static final String CONFLICT = """
            {"timestamp":"2026-12-16T10:15:30Z","status":409,"error":"Conflict",
             "message":"Table 3 is already reserved on 2030-12-24 around 19:30","fields":{},
             "details":{"tableId":3,"date":"2030-12-24","time":"19:30","partySize":3}}""";

    static final String UNPROCESSABLE = """
            {"timestamp":"2026-12-16T10:15:30Z","status":422,"error":"Unprocessable Content",
             "message":"Reservation cannot be made",
             "fields":{"partySize":"party of 6 does not fit table 3, which seats 4"}}""";
}