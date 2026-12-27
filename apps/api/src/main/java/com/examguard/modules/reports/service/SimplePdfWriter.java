package com.examguard.modules.reports.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight, zero-dependency valid PDF 1.4 document generator using built-in Type1 Helvetica.
 * Safe on minimal Alpine Linux runtimes without system TTF font packages.
 */
public final class SimplePdfWriter {
    private SimplePdfWriter() {}

    public static byte[] renderReport(String title, String subtitle, List<String> lines) {
        List<List<String>> pages = paginate(lines, 44);
        if (pages.isEmpty()) {
            pages.add(List.of("No data available."));
        }

        List<String> objects = new ArrayList<>();
        // 1: Catalog, 2: Pages, 3: Font Regular, 4: Font Bold
        objects.add("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        StringBuilder kids = new StringBuilder();
        int firstPageObjId = 5;
        for (int i = 0; i < pages.size(); i++) {
            kids.append(firstPageObjId + i * 2).append(" 0 R ");
        }
        objects.add("2 0 obj\n<< /Type /Pages /Kids [ " + kids + "] /Count " + pages.size() + " >>\nendobj\n");
        objects.add("3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n");
        objects.add("4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>\nendobj\n");

        for (int p = 0; p < pages.size(); p++) {
            int pageObjId = firstPageObjId + p * 2;
            int contentObjId = pageObjId + 1;

            StringBuilder stream = new StringBuilder();
            stream.append("BT\n");
            int y = 790;
            if (p == 0) {
                stream.append("/F2 14 Tf\n48 ").append(y).append(" Td\n(")
                        .append(escapePdf(toAsciiSafe(title))).append(") Tj\n");
                y -= 20;
                stream.append("/F1 9 Tf\n0 -20 Td\n(")
                        .append(escapePdf(toAsciiSafe(subtitle))).append(") Tj\n");
                y -= 24;
                stream.append("0 -24 Td\n/F1 10 Tf\n");
            } else {
                stream.append("/F1 10 Tf\n48 ").append(y).append(" Td\n");
            }

            for (String rawLine : pages.get(p)) {
                for (String wrapped : wrapLine(toAsciiSafe(rawLine), 92)) {
                    stream.append("(").append(escapePdf(wrapped)).append(") Tj\n0 -15 Td\n");
                }
            }
            stream.append("ET\n");
            byte[] streamBytes = stream.toString().getBytes(StandardCharsets.ISO_8859_1);

            objects.add(pageObjId + " 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
                    + "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents " + contentObjId + " 0 R >>\nendobj\n");
            objects.add(contentObjId + " 0 obj\n<< /Length " + streamBytes.length + " >>\nstream\n"
                    + stream + "endstream\nendobj\n");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeAscii(out, "%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0);
        for (String obj : objects) {
            offsets.add(out.size());
            writeAscii(out, obj);
        }
        int xrefPos = out.size();
        writeAscii(out, "xref\n0 " + (objects.size() + 1) + "\n");
        writeAscii(out, "0000000000 65535 f \n");
        for (int i = 1; i <= objects.size(); i++) {
            writeAscii(out, String.format("%010d 00000 n \n", offsets.get(i)));
        }
        writeAscii(out, "trailer\n<< /Size " + (objects.size() + 1) + " /Root 1 0 R >>\nstartxref\n" + xrefPos + "\n%%EOF\n");
        return out.toByteArray();
    }

    private static List<List<String>> paginate(List<String> lines, int perPage) {
        List<List<String>> result = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String line : lines) {
            current.add(line);
            if (current.size() >= perPage) {
                result.add(current);
                current = new ArrayList<>();
            }
        }
        if (!current.isEmpty()) {
            result.add(current);
        }
        return result;
    }

    private static List<String> wrapLine(String text, int maxLen) {
        if (text.length() <= maxLen) return List.of(text);
        List<String> parts = new ArrayList<>();
        int idx = 0;
        while (idx < text.length()) {
            int end = Math.min(text.length(), idx + maxLen);
            parts.add(text.substring(idx, end));
            idx = end;
        }
        return parts;
    }

    private static String toAsciiSafe(String input) {
        if (input == null) return "";
        String replaced = input.replace('Đ', 'D').replace('đ', 'd');
        String normalized = Normalizer.normalize(replaced, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        StringBuilder sb = new StringBuilder(normalized.length());
        for (char c : normalized.toCharArray()) {
            sb.append(c >= 32 && c <= 126 ? c : ' ');
        }
        return sb.toString();
    }

    private static String escapePdf(String s) {
        return s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
    }

    private static void writeAscii(ByteArrayOutputStream out, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.ISO_8859_1);
        out.write(bytes, 0, bytes.length);
    }
}

