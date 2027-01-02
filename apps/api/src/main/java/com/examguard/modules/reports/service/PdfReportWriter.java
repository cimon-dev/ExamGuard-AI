package com.examguard.modules.reports.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.zip.Deflater;

/** Lays report tables out on A4 pages. Needs no fonts or libraries from the operating system. */
final class PdfReportWriter {

    private static final PdfFont REGULAR = PdfFont.load("/fonts/report-regular.ttf");
    private static final PdfFont BOLD = PdfFont.load("/fonts/report-bold.ttf");

    private static final double PAGE_WIDTH = 595;
    private static final double PAGE_HEIGHT = 842;
    private static final double MARGIN = 36;
    private static final double TABLE_WIDTH = PAGE_WIDTH - 2 * MARGIN;
    private static final double FOOTER = 20;
    private static final double TEXT_SIZE = 8.5;
    private static final double LINE_HEIGHT = 11;
    private static final double CELL_PADDING = 4;
    private static final int MAX_CELL_LINES = 12;

    private static final String INK = "0.090 0.098 0.110";
    private static final String MUTED = "0.408 0.439 0.478";
    private static final String LINE = "0.867 0.882 0.902";
    private static final String HEADER_FILL = "0.969 0.973 0.980";

    private final List<StringBuilder> pages = new ArrayList<>();
    private StringBuilder page;
    private double y;

    private PdfReportWriter() {}

    static byte[] render(String title, String subtitle, List<ReportSection> sections) {
        PdfReportWriter writer = new PdfReportWriter();
        writer.newPage();
        for (String line : wrap(title, BOLD, 14, TABLE_WIDTH)) {
            writer.y -= 18;
            writer.text(line, MARGIN, writer.y, BOLD, 14, INK);
        }
        writer.y -= 14;
        writer.text(subtitle, MARGIN, writer.y, REGULAR, TEXT_SIZE, MUTED);
        for (ReportSection section : sections) {
            writer.section(section);
        }
        return writer.toBytes();
    }

    // ------------------------------------------------------------------ layout

    private void section(ReportSection section) {
        double[] widths = columnWidths(section);
        boolean[] numeric = numericColumns(section);
        List<List<String>> header = wrapRow(section.headers(), widths, BOLD);
        List<List<String>> firstRow = section.rows().isEmpty() ? List.of() : wrapRow(section.rows().get(0), widths, REGULAR);
        if (y - 34 - rowHeight(header) - rowHeight(firstRow) < MARGIN + FOOTER) {
            newPage();
        }
        y -= 26;
        text(section.title(), MARGIN, y, BOLD, 10.5, INK);
        y -= 8;
        headerRow(header, numeric, widths);

        if (section.rows().isEmpty()) {
            y -= LINE_HEIGHT + CELL_PADDING;
            text("Chưa có dữ liệu", MARGIN + CELL_PADDING, y, REGULAR, TEXT_SIZE, MUTED);
            return;
        }
        for (List<Object> row : section.rows()) {
            List<List<String>> lines = wrapRow(row, widths, REGULAR);
            if (y - rowHeight(lines) < MARGIN + FOOTER) {
                newPage();
                headerRow(header, numeric, widths);
            }
            row(lines, numeric, widths, REGULAR);
        }
    }

    private void headerRow(List<List<String>> lines, boolean[] numeric, double[] widths) {
        double height = rowHeight(lines);
        page.append(HEADER_FILL).append(" rg ").append(num(MARGIN)).append(num(y - height))
                .append(num(Arrays.stream(widths).sum())).append(num(height)).append("re f\n");
        row(lines, numeric, widths, BOLD);
    }

    private void row(List<List<String>> lines, boolean[] numeric, double[] widths, PdfFont font) {
        double x = MARGIN;
        for (int column = 0; column < widths.length; column++) {
            double baseline = y - CELL_PADDING - TEXT_SIZE;
            for (String line : lines.get(column)) {
                double indent = numeric[column] ? widths[column] - CELL_PADDING - font.width(line, TEXT_SIZE) : CELL_PADDING;
                text(line, x + indent, baseline, font, TEXT_SIZE, INK);
                baseline -= LINE_HEIGHT;
            }
            x += widths[column];
        }
        y -= rowHeight(lines);
        page.append(LINE).append(" RG 0.5 w ").append(num(MARGIN)).append(num(y)).append("m ")
                .append(num(x)).append(num(y)).append("l S\n");
    }

    /** Numbers line up on the right, together with their heading. */
    private static boolean[] numericColumns(ReportSection section) {
        boolean[] numeric = new boolean[section.headers().size()];
        for (List<Object> row : section.rows()) {
            for (int column = 0; column < numeric.length; column++) {
                numeric[column] |= row.get(column) instanceof Number;
            }
        }
        return numeric;
    }

    private static double rowHeight(List<List<String>> lines) {
        int most = lines.stream().mapToInt(List::size).max().orElse(1);
        return most * LINE_HEIGHT + 2 * CELL_PADDING - 2;
    }

    private static List<List<String>> wrapRow(List<?> cells, double[] widths, PdfFont font) {
        List<List<String>> wrapped = new ArrayList<>();
        for (int column = 0; column < widths.length; column++) {
            String text = column < cells.size() ? ReportSection.text(cells.get(column)) : "";
            wrapped.add(wrap(text, font, TEXT_SIZE, widths[column] - 2 * CELL_PADDING));
        }
        return wrapped;
    }

    /** Narrow columns keep the width of their content; the wide ones share what is left and wrap. */
    private static double[] columnWidths(ReportSection section) {
        int columns = section.headers().size();
        double[] natural = new double[columns];
        for (int column = 0; column < columns; column++) {
            natural[column] = BOLD.width(section.headers().get(column), TEXT_SIZE);
            for (List<Object> row : section.rows()) {
                if (column < row.size()) {
                    natural[column] = Math.max(natural[column], REGULAR.width(ReportSection.text(row.get(column)), TEXT_SIZE));
                }
            }
            natural[column] += 2 * CELL_PADDING + 1;
        }

        double[] widths = new double[columns];
        double left = TABLE_WIDTH;
        int open = columns;
        boolean settled = false;
        while (!settled && open > 0) {
            settled = true;
            double share = left / open;
            for (int column = 0; column < columns; column++) {
                if (widths[column] == 0 && natural[column] <= share) {
                    widths[column] = natural[column];
                    left -= natural[column];
                    open--;
                    settled = false;
                }
            }
        }
        for (int column = 0; column < columns; column++) {
            if (widths[column] == 0) {
                widths[column] = left / open;
            }
        }
        return widths;
    }

    private static List<String> wrap(String text, PdfFont font, double size, double width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (font.width(longer, size) <= width) {
                line.setLength(0);
                line.append(longer);
                continue;
            }
            if (!line.isEmpty()) {
                lines.add(line.toString());
                line.setLength(0);
            }
            for (int codePoint : word.codePoints().toArray()) {
                String next = Character.toString(codePoint);
                if (!line.isEmpty() && font.width(line + next, size) > width) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                line.append(next);
            }
        }
        lines.add(line.toString());
        if (lines.size() > MAX_CELL_LINES) {
            lines = new ArrayList<>(lines.subList(0, MAX_CELL_LINES));
            lines.set(MAX_CELL_LINES - 1, lines.get(MAX_CELL_LINES - 1) + "…");
        }
        return lines;
    }

    private void newPage() {
        page = new StringBuilder();
        pages.add(page);
        y = PAGE_HEIGHT - MARGIN;
    }

    private void text(String text, double x, double baseline, PdfFont font, double size, String color) {
        if (text.isEmpty()) return;
        page.append("BT ").append(font == BOLD ? "/F2 " : "/F1 ").append(num(size)).append("Tf ").append(color).append(" rg ")
                .append(num(x)).append(num(baseline)).append("Td <").append(font.encode(text)).append("> Tj ET\n");
    }

    private static String num(double value) {
        return String.format(Locale.ROOT, "%.2f ", value);
    }

    // ------------------------------------------------------------------ file

    private byte[] toBytes() {
        for (int i = 0; i < pages.size(); i++) {
            page = pages.get(i);
            String label = "Trang " + (i + 1) + "/" + pages.size();
            text(label, PAGE_WIDTH - MARGIN - REGULAR.width(label, TEXT_SIZE), MARGIN, REGULAR, TEXT_SIZE, MUTED);
        }

        int firstPage = 13;
        List<byte[]> objects = new ArrayList<>();
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R /Lang (vi-VN) >>"));
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) {
            kids.append(firstPage + i * 2).append(" 0 R ");
        }
        objects.add(ascii("<< /Type /Pages /Kids [" + kids + "] /Count " + pages.size() + " >>"));
        addFont(objects, REGULAR, "ReportSans", 3);
        addFont(objects, BOLD, "ReportSans-Bold", 8);
        for (int i = 0; i < pages.size(); i++) {
            objects.add(ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842]"
                    + " /Resources << /Font << /F1 3 0 R /F2 8 0 R >> >> /Contents " + (firstPage + i * 2 + 1) + " 0 R >>"));
            objects.add(stream(ascii(pages.get(i).toString()), ""));
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(ascii("%PDF-1.5\n%"));
        out.writeBytes(new byte[] {(byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'}); // marks the file as binary
        StringBuilder offsets = new StringBuilder("0000000000 65535 f \n");
        for (int i = 0; i < objects.size(); i++) {
            offsets.append(String.format("%010d 00000 n \n", out.size()));
            out.writeBytes(ascii((i + 1) + " 0 obj\n"));
            out.writeBytes(objects.get(i));
            out.writeBytes(ascii("\nendobj\n"));
        }
        int tableStart = out.size();
        int size = objects.size() + 1;
        out.writeBytes(ascii("xref\n0 " + size + "\n" + offsets
                + "trailer\n<< /Size " + size + " /Root 1 0 R >>\nstartxref\n" + tableStart + "\n%%EOF\n"));
        return out.toByteArray();
    }

    /** Five objects from the given number on: font, glyph font, descriptor, font file, letters of the glyphs. */
    private static void addFont(List<byte[]> objects, PdfFont font, String name, int first) {
        objects.add(ascii("<< /Type /Font /Subtype /Type0 /BaseFont /" + name + " /Encoding /Identity-H"
                + " /DescendantFonts [" + (first + 1) + " 0 R] /ToUnicode " + (first + 4) + " 0 R >>"));
        objects.add(ascii("<< /Type /Font /Subtype /CIDFontType2 /BaseFont /" + name + " /CIDToGIDMap /Identity"
                + " /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >>"
                + " /FontDescriptor " + (first + 2) + " 0 R /W " + font.widthsArray() + " >>"));
        objects.add(ascii(font.descriptor(name, (first + 3) + " 0 R")));
        objects.add(stream(font.file(), " /Length1 " + font.file().length));
        objects.add(stream(ascii(font.toUnicodeMap()), ""));
    }

    private static byte[] stream(byte[] content, String extra) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        deflater.setInput(content);
        deflater.finish();
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (!deflater.finished()) {
            packed.write(buffer, 0, deflater.deflate(buffer));
        }
        deflater.end();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(ascii("<< /Filter /FlateDecode /Length " + packed.size() + extra + " >>\nstream\n"));
        out.writeBytes(packed.toByteArray());
        out.writeBytes(ascii("\nendstream"));
        return out.toByteArray();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }
}
