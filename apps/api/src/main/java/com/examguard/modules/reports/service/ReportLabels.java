package com.examguard.modules.reports.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/** Vietnamese names of the business codes, so that report files read like the screens. */
final class ReportLabels {

    private static final String UNKNOWN = "Khác";
    private static final Properties LABELS = load();

    private ReportLabels() {}

    static String of(String group, String code) {
        return LABELS.getProperty(group + "." + code, UNKNOWN);
    }

    /** An incident escalated from proctoring carries the type of the alert behind its prefix. */
    static String incidentType(String code) {
        String own = LABELS.getProperty("incidentType." + code);
        return own != null ? own : of("alert", code.replaceFirst("^PROCTORING_", ""));
    }

    private static Properties load() {
        Properties labels = new Properties();
        try (InputStream in = ReportLabels.class.getResourceAsStream("/report-labels.properties")) {
            labels.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return labels;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
