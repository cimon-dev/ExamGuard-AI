package com.examguard.modules.reports.service;

import java.math.BigDecimal;
import java.util.List;

/** One table of a report. Cells are text or numbers; numbers stay numbers in Excel. Null leaves the cell empty. */
record ReportSection(String title, List<String> headers, List<List<Object>> rows) {

    static String text(Object cell) {
        if (cell == null) return "";
        if (cell instanceof BigDecimal n) return n.signum() == 0 ? "0" : n.stripTrailingZeros().toPlainString();
        if (cell instanceof Double n) return text(BigDecimal.valueOf(n));
        return cell.toString();
    }
}
