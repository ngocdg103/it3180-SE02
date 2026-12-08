package com.bluemoon.models;

import java.time.LocalDate;

/**
 * US-019 AC03 filter. Every field except page/pageSize is optional (null = no filter).
 * actorUsername: exact username, case-insensitive. fromDate/toDate: inclusive calendar days in Asia/Bangkok.
 * page is 1-based; pageSize 1..100. Order is fixed: newest first (occurred_at DESC, id DESC).
 */
public record AuditQuery(String actorUsername, LocalDate fromDate, LocalDate toDate, int page, int pageSize) {
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    public static AuditQuery firstPage(String actorUsername, LocalDate fromDate, LocalDate toDate) {
        return new AuditQuery(actorUsername, fromDate, toDate, 1, DEFAULT_PAGE_SIZE);
    }
}
