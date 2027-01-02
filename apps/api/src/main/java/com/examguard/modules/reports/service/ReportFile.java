package com.examguard.modules.reports.service;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The content of a report, and its form as a CSV, Excel or PDF file.
 *
 * @param about what the report covers, as pairs of a name and its value
 */
record ReportFile(String title, List<List<Object>> about, List<ReportSection> sections) {

    /** The first table starts at the top, so other programs can import it as it is. */
    byte[] toCsv() {
        StringBuilder out = new StringBuilder("\uFEFF"); // Tells Excel that the text is UTF-8.
        for (ReportSection section : sectionsWithAbout()) {
            if (section != sections.get(0)) {
                out.append("\r\n").append(csvLine(List.of(section.title())));
            }
            out.append(csvLine(section.headers()));
            section.rows().forEach(row -> out.append(csvLine(row)));
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    byte[] toXlsx() throws IOException {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Font bold = workbook.createFont();
            bold.setBold(true);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(bold);
            for (ReportSection section : sectionsWithAbout()) {
                writeSheet(workbook.createSheet(WorkbookUtil.createSafeSheetName(section.title())), section, headerStyle);
            }
            workbook.write(out);
            return out.toByteArray();
        }
    }

    byte[] toPdf() {
        String subtitle = about.stream()
                .map(pair -> pair.get(0) + " " + pair.get(1))
                .collect(Collectors.joining(" · "));
        return PdfReportWriter.render(title, subtitle, sections);
    }

    /** A table or a sheet has no page heading, so there the same facts come last as a section of their own. */
    private List<ReportSection> sectionsWithAbout() {
        List<List<Object>> facts = new ArrayList<>(about);
        facts.add(0, List.of("Báo cáo", title));
        List<ReportSection> all = new ArrayList<>(sections);
        all.add(new ReportSection("Thông tin báo cáo", List.of("Mục", "Giá trị"), facts));
        return all;
    }

    private static void writeSheet(Sheet sheet, ReportSection section, CellStyle headerStyle) {
        Row header = sheet.createRow(0);
        for (int column = 0; column < section.headers().size(); column++) {
            Cell cell = header.createCell(column);
            cell.setCellValue(section.headers().get(column));
            cell.setCellStyle(headerStyle);
        }
        sheet.createFreezePane(0, 1);

        int rowIndex = 1;
        for (List<Object> values : section.rows()) {
            Row row = sheet.createRow(rowIndex++);
            for (int column = 0; column < values.size(); column++) {
                Object value = values.get(column);
                if (value instanceof Number number) {
                    row.createCell(column).setCellValue(number.doubleValue());
                } else if (value != null) {
                    row.createCell(column).setCellValue(value.toString());
                }
            }
        }
        for (int column = 0; column < section.headers().size(); column++) {
            // Excel counts widths in 1/256 of a character. POI's own auto-size needs fonts the server does not have.
            sheet.setColumnWidth(column, (Math.min(60, longestText(section, column)) + 3) * 256);
        }
    }

    private static int longestText(ReportSection section, int column) {
        int longest = section.headers().get(column).length();
        for (List<Object> row : section.rows()) {
            longest = Math.max(longest, ReportSection.text(row.get(column)).length());
        }
        return longest;
    }

    private static String csvLine(List<?> cells) {
        return cells.stream().map(ReportFile::csvCell).collect(Collectors.joining(",", "", "\r\n"));
    }

    private static String csvCell(Object value) {
        String text = ReportSection.text(value);
        if (!(value instanceof Number) && !text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text; // Otherwise Excel would run the text as a formula.
        }
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
