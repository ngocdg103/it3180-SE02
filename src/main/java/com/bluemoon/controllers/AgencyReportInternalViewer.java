package com.bluemoon.controllers;

import com.bluemoon.models.AgencyReportLimits;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Controlled non-network internal HTML viewer for US-017 synthetic demo reports.
 *
 * <p>Validates and parses static 5-column HTML delivered synchronously by {@code AgencyReportDocument.present}
 * without WebView, JavaScript, popups, network fetches, file/save/print/clipboard/browser actions, or
 * retaining the raw HTML string after presentation.
 */
final class AgencyReportInternalViewer {
    private static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final DateTimeFormatter AS_OF_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);
    private static final Pattern ROW_PATTERN = Pattern.compile("<tr>(.*?)</tr>", Pattern.DOTALL);
    private static final Pattern CELL_PATTERN = Pattern.compile("<td>(.*?)</td>", Pattern.DOTALL);
    private static final List<String> FORBIDDEN_CONSTRUCTS = List.of(
            "<script", "javascript:", "http://", "https://", "<iframe", "<form",
            "onerror=", "onload=", "<object", "<embed", "<link", "<base");

    private final VBox container = new VBox(8);
    private final Label headerLabel = new Label("Chưa có báo cáo nội bộ.");
    private final Label metaLabel = new Label("—");
    private final TableView<ViewerRow> table = new TableView<>();
    private boolean hasContent;

    AgencyReportInternalViewer() {
        container.setId("agencyReportViewer");
        headerLabel.setId("agencyReportViewerHeader");
        metaLabel.setId("agencyReportViewerMeta");
        table.setId("agencyReportViewerTable");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("Không có nội dung báo cáo."));

        TableColumn<ViewerRow, String> codeCol = new TableColumn<>("Mã cư dân");
        codeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().residentCode()));
        TableColumn<ViewerRow, String> nameCol = new TableColumn<>("Họ và tên");
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().fullName()));
        TableColumn<ViewerRow, String> householdCol = new TableColumn<>("Mã hộ");
        householdCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().householdCode()));
        TableColumn<ViewerRow, String> apartmentCol = new TableColumn<>("Mã căn hộ");
        apartmentCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().apartmentCode()));
        TableColumn<ViewerRow, String> statusCol = new TableColumn<>("Trạng thái cư trú");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));

        table.getColumns().setAll(List.of(codeCol, nameCol, householdCol, apartmentCol, statusCol));
        VBox.setVgrow(table, Priority.ALWAYS);
        container.getChildren().addAll(headerLabel, metaLabel, table);
        container.setVisible(false);
        container.setManaged(false);
    }

    Parent view() {
        return container;
    }

    boolean hasContent() {
        return hasContent;
    }

    /**
     * Parses and renders the static 5-column HTML synchronously without retaining the raw HTML string.
     *
     * @return {@code true} if the HTML is safe, bounded, and matches the expected row count
     */
    boolean displayHtml(String html, int expectedCount, Instant expectedAsOf, int expectedUtf8Bytes) {
        clear();
        if (html == null || html.isBlank() || expectedCount <= 0 || expectedCount > AgencyReportLimits.MAX_ROWS) {
            return false;
        }
        byte[] encoded = html.getBytes(StandardCharsets.UTF_8);
        if (encoded.length > AgencyReportLimits.MAX_DOCUMENT_BYTES || encoded.length != expectedUtf8Bytes) {
            return false;
        }
        String lower = html.toLowerCase(Locale.ROOT);
        for (String forbidden : FORBIDDEN_CONSTRUCTS) {
            if (lower.contains(forbidden)) {
                return false;
            }
        }
        if (!html.contains("SYNTHETIC DEMO") || !html.contains(AgencyReportLimits.REFERENCE)) {
            return false;
        }
        int tbodyStart = html.indexOf("<tbody>");
        int tbodyEnd = html.indexOf("</tbody>");
        if (tbodyStart < 0 || tbodyEnd <= tbodyStart) {
            return false;
        }
        String tbody = html.substring(tbodyStart + "<tbody>".length(), tbodyEnd);
        List<ViewerRow> parsedRows = new ArrayList<>();
        Matcher rowMatcher = ROW_PATTERN.matcher(tbody);
        while (rowMatcher.find()) {
            if (parsedRows.size() >= AgencyReportLimits.MAX_ROWS) {
                return false;
            }
            List<String> cells = new ArrayList<>(5);
            Matcher cellMatcher = CELL_PATTERN.matcher(rowMatcher.group(1));
            while (cellMatcher.find()) {
                cells.add(unescapeHtml(cellMatcher.group(1)));
            }
            if (cells.size() != 5) {
                return false;
            }
            parsedRows.add(new ViewerRow(cells.get(0), cells.get(1), cells.get(2), cells.get(3), cells.get(4)));
        }
        if (parsedRows.size() != expectedCount) {
            return false;
        }

        headerLabel.setText("SYNTHETIC DEMO — " + AgencyReportLimits.RECEIVER
                + " / " + AgencyReportLimits.UNIT + " (" + AgencyReportLimits.REFERENCE + ")");
        String asOfText = expectedAsOf == null ? "—" : AS_OF_FORMAT.format(expectedAsOf);
        metaLabel.setText("Mục đích: " + AgencyReportLimits.PURPOSE
                + " | Thời điểm: " + asOfText
                + " | Số dòng: " + expectedCount
                + " | Kích thước UTF-8: " + expectedUtf8Bytes + " bytes");
        table.setItems(FXCollections.observableArrayList(parsedRows));
        container.setVisible(true);
        container.setManaged(true);
        hasContent = true;
        return true;
    }

    void clear() {
        hasContent = false;
        headerLabel.setText("Chưa có báo cáo nội bộ.");
        metaLabel.setText("—");
        table.getItems().clear();
        container.setVisible(false);
        container.setManaged(false);
    }

    private static String unescapeHtml(String value) {
        return value
                .replace("&#39;", "'")
                .replace("&quot;", "\"")
                .replace("&gt;", ">")
                .replace("&lt;", "<")
                .replace("&amp;", "&");
    }

    private record ViewerRow(
            String residentCode,
            String fullName,
            String householdCode,
            String apartmentCode,
            String status) {
    }
}
