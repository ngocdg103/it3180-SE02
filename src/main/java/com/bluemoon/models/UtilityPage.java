package com.bluemoon.models;

import java.util.List;
import java.util.Objects;

/** US-023 immutable paginated result (U-Q5). */
public record UtilityPage<T>(
        List<T> items,
        int page,
        int pageSize,
        long totalCount,
        boolean hasNext) {
    public UtilityPage {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        if (page < 0 || pageSize < 1 || pageSize > UtilityFilter.MAX_PAGE_SIZE || totalCount < 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }
}
