package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.*;
import java.util.zip.*;

/** ASCII rows, newest first. Callers must supply constant event names only. */
final class AuditLog {
    static final int MAX_ROWS = 200, MAX_LENGTH = MAX_ROWS * 112;
    private static final Pattern ROW = Pattern.compile(
        "[0-9]{1,12} (MANAGER|STUDY|UPDATE|PORTRAIT) (ERROR|OK) (?:([A-Z]+(?:_[A-Z]+)*)|"
        + "IMPORT #[0-9A-F]{8} (?:AKAGI|MORTAL) [34]P (?:UNKNOWN|ONNX|SAFETENSORS|PTH) "
        + "(?:OPEN|COPY|VALIDATE|INFER|SAVE|DONE) [0-9]{1,9}MS(?: (ACCESS|MISSING|MEMORY|TIMEOUT|RUNTIME|TRUNCATED|FORMAT|INFERENCE|IO|OTHER|LIMIT))?)");

    private static Matcher valid(String row) {
        if (row.length() >= 112) return null;
        Matcher m = ROW.matcher(row);
        if (!m.matches()) return null;
        if (m.group(3) != null) return m.group(3).length() <= 48 ? m : null;
        return m.group(1).equals("STUDY") && m.group(2).equals("ERROR") == (m.group(4) != null) ? m : null;
    }

    static String without(String rows, String category) {
        if (category == null || category.isEmpty() || rows.length() > MAX_LENGTH) return rows;
        StringBuilder kept = new StringBuilder();
        for (String row : rows.split("\n")) {
            Matcher m = valid(row);
            if (m != null && !category.equals(m.group(1))) kept.append(row).append('\n');
        }
        return kept.toString();
    }

    static String add(String rows, long millis, String category, String event, boolean error) {
        if (category == null || category.length() > 8 || event == null || event.length() > 80) return rows;
        String line = millis / 60000 + " " + category + (error ? " ERROR " : " OK ") + event;
        if (valid(line) == null) return rows;
        StringBuilder next = new StringBuilder(line).append('\n');
        if (rows.length() <= MAX_LENGTH) {
            int count = 1;
            for (String old : rows.split("\n")) {
                if (count == MAX_ROWS) break;
                if (valid(old) == null) continue;
                next.append(old).append('\n');
                count++;
            }
        }
        return next.toString();
    }

    static String filter(String rows, String category, boolean errors, String query) {
        if (rows.length() > MAX_LENGTH) return "";
        String term = query.trim().toUpperCase(Locale.ROOT);
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (String row : rows.split("\n")) {
            Matcher m = valid(row);
            if (m == null || (!category.isEmpty() && !category.equals(m.group(1)))
                    || (errors && !m.group(2).equals("ERROR"))) continue;
            int space = row.indexOf(' ');
            long minute = Long.parseLong(row.substring(0, space));
            String formatted = java.time.Instant.ofEpochSecond(minute * 60) + row.substring(space);
            if (!formatted.contains(term)) continue;
            text.append(formatted).append('\n');
            if (++count == MAX_ROWS) break;
        }
        return text.toString();
    }

    static byte[] archive(String summary, String filtered) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("summary.txt"));
            zip.write(summary.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("events.txt"));
            zip.write(filtered.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }
}
