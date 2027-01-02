package com.examguard.modules.reports.service;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.InflaterInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class ReportFileTest {

    private static final PdfFont FONT = PdfFont.load("/fonts/report-regular.ttf");

    private static ReportFile report(List<List<Object>> rows) {
        return new ReportFile("Kết quả thi", List.of(List.of("Mã ca thi", "CA-01")), List.of(
                new ReportSection("Kết quả từng thí sinh", List.of("Họ và tên", "Điểm"), rows),
                new ReportSection("Tổng quan", List.of("Mục", "Giá trị"), List.of(List.of("Đạt", 1)))));
    }

    @Test
    void csvStartsWithTheStudentsAndNeverRunsTheirNamesAsFormulas() {
        String csv = new String(report(List.of(
                Arrays.asList("=HYPERLINK(\"x\")", new BigDecimal("7.50")),
                Arrays.asList("Nguyễn Thị Ánh", null),
                Arrays.asList("Trần \"Bo\"", new BigDecimal("-1")))).toCsv(), StandardCharsets.UTF_8);

        assertThat(csv).isEqualTo("\uFEFF\"Họ và tên\",\"Điểm\"\r\n"
                + "\"'=HYPERLINK(\"\"x\"\")\",\"7.5\"\r\n"
                + "\"Nguyễn Thị Ánh\",\"\"\r\n"
                + "\"Trần \"\"Bo\"\"\",\"-1\"\r\n"
                + "\r\n\"Tổng quan\"\r\n\"Mục\",\"Giá trị\"\r\n\"Đạt\",\"1\"\r\n"
                + "\r\n\"Thông tin báo cáo\"\r\n\"Mục\",\"Giá trị\"\r\n\"Báo cáo\",\"Kết quả thi\"\r\n\"Mã ca thi\",\"CA-01\"\r\n");
    }

    @Test
    void theFontHasEveryVietnameseLetterAndCommonSymbols() {
        String letters = "aàảãáạăằẳẵắặâầẩẫấậeèẻẽéẹêềểễếệiìỉĩíịoòỏõóọôồổỗốộơờởỡớợuùủũúụưừửữứựyỳỷỹýỵđ";
        (letters + letters.toUpperCase()).codePoints().forEach(cp -> assertThat(FONT.canShow(cp)).as(Character.toString(cp)).isTrue());
        "√∑∫∞≠≈≤≥±×÷πΔΩαβθ∈∉⊂∪∩∅∀∃⇒⇔→²³⁴₁₂°%€₫".codePoints()
                .forEach(cp -> assertThat(FONT.canShow(cp)).as(Character.toString(cp)).isTrue());
        // The same name typed with separate marks reads the same.
        assertThat(FONT.encode("Nguye\u0302\u0303n")).isEqualTo(FONT.encode("Nguyễn"));
    }

    @Test
    void pdfKeepsAccentsAndRepeatsTheHeaderOnEveryPage() throws Exception {
        List<List<Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 120; i++) {
            rows.add(List.of("Nguyễn Thị Ánh " + i, new BigDecimal("7.5")));
        }
        byte[] pdf = report(rows).toPdf();
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);

        // Every object is where the cross-reference table says it is.
        int table = Integer.parseInt(raw.substring(raw.lastIndexOf("startxref\n") + 10, raw.lastIndexOf("\n%%EOF")));
        assertThat(raw.startsWith("xref\n", table)).isTrue();
        Matcher entries = Pattern.compile("(\\d{10}) 00000 n ").matcher(raw.substring(table));
        int number = 0;
        while (entries.find()) {
            assertThat(raw.startsWith(++number + " 0 obj\n", Integer.parseInt(entries.group(1)))).isTrue();
        }

        List<String> pages = new ArrayList<>();
        Matcher streams = Pattern.compile("<< /Filter /FlateDecode /Length (\\d+) >>\nstream\n").matcher(raw);
        while (streams.find()) {
            byte[] packed = Arrays.copyOfRange(pdf, streams.end(), streams.end() + Integer.parseInt(streams.group(1)));
            String content = new String(new InflaterInputStream(new ByteArrayInputStream(packed)).readAllBytes(), StandardCharsets.ISO_8859_1);
            if (content.contains(" Tf ")) pages.add(content);
        }
        assertThat(pages).hasSizeGreaterThan(2);
        assertThat(pages.get(0)).contains(FONT.encode("Nguyễn Thị Ánh 1"));
        assertThat(String.join("", pages)).contains(FONT.encode("Nguyễn Thị Ánh 120"));
        assertThat(pages).allMatch(page -> page.contains(FONT.encode("Trang ").substring(0, 20)));
        String header = PdfFont.load("/fonts/report-bold.ttf").encode("Họ và tên");
        assertThat(pages.subList(0, pages.size() - 1)).allMatch(page -> page.contains(header));
    }
}
