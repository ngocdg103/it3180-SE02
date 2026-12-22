package com.bluemoon.dao;

import com.bluemoon.models.FeeCatalog.*;
import java.sql.SQLException;
import java.util.*;

/** Data boundary only. Caller Service must authorize before access and bind previews to a live session. */
public interface FeeCatalogRepository {
    Snapshot preview(Filter filter) throws SQLException;
    /** Re-read one snapshot, reject source changes, then select atomically (never partial output). */
    List<Row> selectedIfUnchanged(Snapshot trustedPreview, Collection<String> codes) throws SQLException, StaleCatalogException;
    final class StaleCatalogException extends Exception {
        public StaleCatalogException() { super("Catalog changed; preview and confirm again"); }
    }
}
