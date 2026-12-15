package com.bluemoon.views;

import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.models.FeeRate;
import java.nio.file.Path;
import java.util.*;

/** UI boundary implemented by FeeCatalogService. No production menu registration or fake default. */
public interface FeeCatalogGateway {
    enum Outcome { SUCCESS, VALIDATION_ERROR, NOT_FOUND, STALE_PREVIEW, DENIED, SYSTEM_ERROR }
    record Result<T>(Outcome outcome,T data) {
        public Result {
            Objects.requireNonNull(outcome);
            if ((outcome==Outcome.SUCCESS)!=(data!=null)) throw new IllegalArgumentException("Result payload/outcome mismatch");
        }
        public static <T> Result<T> success(T value) { return new Result<>(Outcome.SUCCESS,value); }
        public static <T> Result<T> failure(Outcome outcome) { return new Result<>(outcome,null); }
    }
    /** Token must be issued and resolved server-side by Service, bound to the current login session. */
    record Preview(UUID token, Snapshot snapshot) {
        public Preview { Objects.requireNonNull(token); Objects.requireNonNull(snapshot); }
    }
    record ExportRequest(UUID previewToken, List<String> codes, Metadata metadata, Path target) {
        public ExportRequest {
            Objects.requireNonNull(previewToken); Objects.requireNonNull(metadata); Objects.requireNonNull(target);
            Objects.requireNonNull(codes);
            if(codes.isEmpty())throw new IllegalArgumentException("selection");
            var sorted=new TreeSet<String>();for(var code:codes){FeeRate.requireCode(code);sorted.add(code);}codes=List.copyOf(sorted);
        }
    }
    Result<Preview> preview(Filter filter);
    /** UI cancellation/filter changes revoke this preview, including a worker not yet published. */
    default void discardPreview(UUID token) { }
    /** SUCCESS only after durable result audit AND publication. Service rechecks session before publishing. */
    Result<Integer> export(ExportRequest request);
}
