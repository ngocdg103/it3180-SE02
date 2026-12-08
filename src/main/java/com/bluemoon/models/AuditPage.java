package com.bluemoon.models;

import java.util.List;

/** One page of audit rows plus the total number of rows matching the filter. */
public record AuditPage(List<AuditEntry> items, int page, int pageSize, long total) {
    public AuditPage { items = List.copyOf(items); }

    public int pageCount() { return total == 0 ? 0 : (int) ((total + pageSize - 1) / pageSize); }
}
