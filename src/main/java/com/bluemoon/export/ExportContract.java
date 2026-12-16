package com.bluemoon.export;

import java.util.*;

/** Wire contract has no caller-supplied actor, role, session-id or filesystem path. */
public final class ExportContract {
    private ExportContract() {}
    public static final int CHUNK=65536, MAX_BYTES=4194304, MAX_ROWS=1000;
    public enum Outcome {SUCCESS,DENIED,VALIDATION_ERROR,NOT_FOUND,STALE_PREVIEW,BUSY,CAPACITY,UNKNOWN,CONFLICT,EXPIRED,SYSTEM_ERROR}
    public record Reply(Outcome outcome,Map<String,String> data) {
        public Reply {data=Map.copyOf(data);}
        public static Reply ok(Map<String,String> data){return new Reply(Outcome.SUCCESS,data);}
    }
    public static final class Rejected extends Exception {
        public final Outcome outcome;
        public Rejected(Outcome outcome){super(outcome.name());this.outcome=outcome;}
    }
}
