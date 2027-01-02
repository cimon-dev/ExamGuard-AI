package com.examguard.modules.reports.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * A TrueType font to embed in a PDF, with just enough of its tables read to measure and write text.
 * The built-in PDF fonts have no Vietnamese letters, and the runtime image has no fonts at all.
 */
final class PdfFont {

    private final byte[] file;
    private final int unitsPerEm;
    private final int ascent;
    private final int descent;
    private final int[] box = new int[4];
    private final int[] advances;
    private final Map<Integer, Integer> glyphByCodePoint = new TreeMap<>();

    private PdfFont(byte[] file) {
        this.file = file;
        ByteBuffer data = ByteBuffer.wrap(file);
        Map<String, Integer> tables = new HashMap<>();
        int tableCount = u16(data, 4);
        for (int i = 0; i < tableCount; i++) {
            int entry = 12 + i * 16;
            tables.put(new String(file, entry, 4, StandardCharsets.US_ASCII), data.getInt(entry + 8));
        }

        int head = tables.get("head");
        this.unitsPerEm = u16(data, head + 18);
        for (int i = 0; i < 4; i++) {
            box[i] = data.getShort(head + 36 + i * 2);
        }
        int hhea = tables.get("hhea");
        this.ascent = data.getShort(hhea + 4);
        this.descent = data.getShort(hhea + 6);

        int measured = u16(data, hhea + 34);
        this.advances = new int[u16(data, tables.get("maxp") + 4)];
        for (int glyph = 0; glyph < advances.length; glyph++) {
            // Glyphs past the last measured one share its width.
            advances[glyph] = u16(data, tables.get("hmtx") + Math.min(glyph, measured - 1) * 4);
        }
        readCharacterMap(data, tables.get("cmap"));
    }

    static PdfFont load(String resource) {
        try (InputStream in = PdfFont.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing font resource " + resource);
            }
            return new PdfFont(in.readAllBytes());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private void readCharacterMap(ByteBuffer data, int cmap) {
        int subtables = u16(data, cmap + 2);
        for (int i = 0; i < subtables; i++) {
            int table = cmap + data.getInt(cmap + 4 + i * 8 + 4);
            if (u16(data, table) != 12) continue;
            int groups = data.getInt(table + 12);
            for (int g = 0; g < groups; g++) {
                int group = table + 16 + g * 12;
                int first = data.getInt(group);
                int last = data.getInt(group + 4);
                int glyph = data.getInt(group + 8);
                for (int codePoint = first; codePoint <= last; codePoint++) {
                    glyphByCodePoint.put(codePoint, glyph + codePoint - first);
                }
            }
            return;
        }
        throw new IllegalStateException("Font has no format 12 character map");
    }

    boolean canShow(int codePoint) {
        return glyphByCodePoint.containsKey(codePoint);
    }

    double width(String text, double size) {
        long units = clean(text).codePoints().mapToLong(cp -> advances[glyph(cp)]).sum();
        return units * size / unitsPerEm;
    }

    /** The text as hexadecimal glyph numbers, as an Identity-H font expects it. */
    String encode(String text) {
        StringBuilder hex = new StringBuilder();
        clean(text).codePoints().forEach(cp -> hex.append(String.format("%04X", glyph(cp))));
        return hex.toString();
    }

    byte[] file() {
        return file;
    }

    /** Glyph widths in thousandths of the font size. */
    String widthsArray() {
        StringBuilder out = new StringBuilder("[0 [");
        for (int advance : advances) {
            out.append(perThousand(advance)).append(' ');
        }
        return out.append("]]").toString();
    }

    String descriptor(String name, String fileRef) {
        return "<< /Type /FontDescriptor /FontName /" + name + " /Flags 32 /ItalicAngle 0 /StemV 80"
                + " /FontBBox [" + perThousand(box[0]) + " " + perThousand(box[1]) + " " + perThousand(box[2]) + " " + perThousand(box[3]) + "]"
                + " /Ascent " + perThousand(ascent) + " /Descent " + perThousand(descent) + " /CapHeight " + perThousand(ascent)
                + " /FontFile2 " + fileRef + " >>";
    }

    /** Tells viewers which letters the glyph numbers stand for, so that text can be searched and copied. */
    String toUnicodeMap() {
        Map<Integer, Integer> codePointByGlyph = new TreeMap<>();
        glyphByCodePoint.forEach((codePoint, glyph) -> codePointByGlyph.putIfAbsent(glyph, codePoint));
        StringBuilder out = new StringBuilder("""
                /CIDInit /ProcSet findresource begin
                12 dict begin
                begincmap
                /CMapName /Report-UTF16 def
                /CMapType 2 def
                1 begincodespacerange
                <0000> <FFFF>
                endcodespacerange
                """);
        StringBuilder block = new StringBuilder();
        int inBlock = 0;
        for (Map.Entry<Integer, Integer> entry : codePointByGlyph.entrySet()) {
            block.append(String.format("<%04X> <%04X>%n", entry.getKey(), entry.getValue()));
            if (++inBlock == 100) {
                out.append(inBlock).append(" beginbfchar\n").append(block).append("endbfchar\n");
                block.setLength(0);
                inBlock = 0;
            }
        }
        if (inBlock > 0) {
            out.append(inBlock).append(" beginbfchar\n").append(block).append("endbfchar\n");
        }
        return out.append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n").toString();
    }

    private int glyph(int codePoint) {
        Integer glyph = glyphByCodePoint.get(codePoint);
        return glyph != null ? glyph : glyphByCodePoint.get((int) '?');
    }

    /** Vietnamese typed as letter plus separate marks becomes the single letters the font has. */
    private static String clean(String text) {
        return Normalizer.normalize(text.replaceAll("\\s+", " "), Normalizer.Form.NFC);
    }

    private long perThousand(int units) {
        return Math.round(units * 1000.0 / unitsPerEm);
    }

    private static int u16(ByteBuffer data, int offset) {
        return Short.toUnsignedInt(data.getShort(offset));
    }
}
