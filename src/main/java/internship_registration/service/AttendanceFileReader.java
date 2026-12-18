package internship_registration.service;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;


@Component
public class AttendanceFileReader {

    // Any value may be null when the file has no such column
    public record Entry(String email, LocalTime timeIn, LocalTime timeOut, Integer minutes) {
    }


    private static final int MAX_ROWS = 20_000;
    private static final long MAX_UNZIPPED_BYTES = 30L * 1024 * 1024;
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern CLOCK = Pattern.compile(
            "(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?\\s*([AaPp])?\\.?\\s*[Mm]?\\.?");
    private static final Pattern HOURS_PART = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:h|hr|hrs|hour|hours)\\b");
    private static final Pattern MINUTES_PART = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:m|min|mins|minute|minutes)\\b");
    private static final Pattern SECONDS_PART = Pattern.compile("(\\d+)\\s*(?:s|sec|secs|second|seconds)\\b");
    private static final Pattern NUMBER = Pattern.compile("^-?\\d+(?:\\.\\d+)?$");

    public Map<String, Entry> read(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Choose the attendance file to upload");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT).trim();
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("The file could not be read. Please upload it again.");
        }
        List<List<String>> rows;
        if (name.endsWith(".csv") || name.endsWith(".txt")) {
            rows = readCsv(bytes);
        } else if (name.endsWith(".xlsx")) {
            rows = readXlsx(bytes);
        } else if (name.endsWith(".xls")) {
            throw new IllegalArgumentException(
                    "Old Excel files (.xls) are not supported. Open the file in Excel or Google Sheets, save or download it as .xlsx or .csv, and upload that file.");
        } else {
            throw new IllegalArgumentException("Upload an Excel (.xlsx) or CSV (.csv) file");
        }
        return toResult(rows);
    }

    private Map<String, Entry> toResult(List<List<String>> rows) {
        int headerIndex = -1;
        for (int i = 0; i < Math.min(rows.size(), 30) && headerIndex < 0; i++) {
            for (String cell : rows.get(i)) {
                if (cell != null && norm(cell).contains("email") && cell.length() < 60) {
                    headerIndex = i;
                    break;
                }
            }
        }
        if (headerIndex < 0) {
            throw new IllegalArgumentException("No email column found. The file needs a column named \"Email\".");
        }
        List<String> header = rows.get(headerIndex);
        int emailCol = findColumn(header, Set.of(), "email");
        int durationCol = findColumn(header, Set.of(emailCol),
                "duration", "time in call", "attended", "total time", "total hours", "minutes", "hours", "time spent");
        Set<Integer> used = new HashSet<>(Arrays.asList(emailCol, durationCol));
        int inCol = findColumn(header, used, "first seen", "join", "time in", "in time", "start time", "entry", "check in");
        used.add(inCol);
        int outCol = findColumn(header, used, "last seen", "leave", "left", "time out", "out time", "end time", "exit", "check out");
        boolean durationInHours = durationCol >= 0 && norm(header.get(durationCol)).contains("hour")
                && !norm(header.get(durationCol)).contains("min");

        Map<String, Entry> byEmail = new LinkedHashMap<>();
        for (int i = headerIndex + 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            String email = extractEmail(cell(row, emailCol));
            if (email == null) {
                continue;
            }
            LocalTime in = parseTime(cell(row, inCol));
            LocalTime out = parseTime(cell(row, outCol));
            Integer minutes = parseMinutes(cell(row, durationCol), durationInHours);
            Entry old = byEmail.get(email);
            if (old != null) {
                in = earliest(old.timeIn(), in);
                out = latest(old.timeOut(), out);
                minutes = (old.minutes() == null && minutes == null) ? null
                        : (old.minutes() == null ? 0 : old.minutes()) + (minutes == null ? 0 : minutes);
            }
            byEmail.put(email, new Entry(email, in, out, minutes));
        }
        return byEmail;
    }

    private static int findColumn(List<String> header, Set<Integer> skip, String... keywords) {
        for (String keyword : keywords) {
            for (int c = 0; c < header.size(); c++) {
                if (!skip.contains(c) && header.get(c) != null && norm(header.get(c)).contains(keyword)) {
                    return c;
                }
            }
        }
        return -1;
    }

    private static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replace('_', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String cell(List<String> row, int col) {
        return (col < 0 || col >= row.size() || row.get(col) == null) ? "" : row.get(col).trim();
    }

    private static String extractEmail(String value) {
        Matcher m = EMAIL.matcher(value);
        return m.find() ? m.group().toLowerCase(Locale.ROOT) : null;
    }

    private static LocalTime earliest(LocalTime a, LocalTime b) {
        return a == null ? b : (b == null ? a : (a.isBefore(b) ? a : b));
    }

    private static LocalTime latest(LocalTime a, LocalTime b) {
        return a == null ? b : (b == null ? a : (a.isAfter(b) ? a : b));
    }

    /** Accepts "10:05", "10:05 AM", "2026-12-14 10:05:30" or an Excel time number. */
    static LocalTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        if (NUMBER.matcher(v).matches()) {
            double d = Double.parseDouble(v);
            double fraction = d - Math.floor(d);
            if (d < 0 || (fraction == 0 && d >= 1)) {
                return null;
            }
            long seconds = Math.round(fraction * 86_400) % 86_400;
            return LocalTime.ofSecondOfDay(seconds);
        }
        Matcher m = CLOCK.matcher(v);
        while (m.find()) {
            int hour = Integer.parseInt(m.group(1));
            int minute = Integer.parseInt(m.group(2));
            int second = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
            String ampm = m.group(4);
            if (ampm != null) {
                if (hour < 1 || hour > 12) {
                    continue;
                }
                boolean pm = ampm.equalsIgnoreCase("p");
                hour = (hour % 12) + (pm ? 12 : 0);
            }
            if (hour <= 23 && minute <= 59 && second <= 59) {
                return LocalTime.of(hour, minute, second);
            }
        }
        return null;
    }

    /** Accepts "65", "1:05", "1 hr 5 min", "1.5 hours" or an Excel time number. */
    static Integer parseMinutes(String value, boolean numberIsHours) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (NUMBER.matcher(v).matches()) {
            double d = Double.parseDouble(v);
            if (d < 0) {
                return null;
            }
            if (numberIsHours) {
                return (int) Math.round(d * 60);
            }
            if (d > 0 && d < 1 && v.contains(".")) {   // Excel stores a duration like 1:05 as 0.0451 (part of a day)
                return (int) Math.round(d * 1440);
            }
            return (int) Math.round(d);
        }
        Matcher clock = Pattern.compile("^(\\d{1,3}):(\\d{2})(?::(\\d{2}))?$").matcher(v);
        if (clock.matches()) {
            int h = Integer.parseInt(clock.group(1));
            int m = Integer.parseInt(clock.group(2));
            int s = clock.group(3) == null ? 0 : Integer.parseInt(clock.group(3));
            return h * 60 + m + (s >= 30 ? 1 : 0);
        }
        double total = 0;
        boolean found = false;
        Matcher h = HOURS_PART.matcher(v);
        if (h.find()) {
            total += Double.parseDouble(h.group(1)) * 60;
            found = true;
        }
        Matcher m = MINUTES_PART.matcher(v);
        if (m.find()) {
            total += Double.parseDouble(m.group(1));
            found = true;
        }
        Matcher s = SECONDS_PART.matcher(v);
        if (s.find()) {
            total += Integer.parseInt(s.group(1)) / 60.0;
            found = true;
        }
        return found ? (int) Math.round(total) : null;
    }

    static List<List<String>> readCsv(byte[] bytes) {
        String text;
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            text = new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        } else if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            text = new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        } else {
            text = new String(bytes, StandardCharsets.UTF_8);
            if (text.startsWith("﻿")) {
                text = text.substring(1);
            }
        }
        char delimiter = detectDelimiter(text);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
            } else if (ch == '"') {
                inQuotes = true;
            } else if (ch == delimiter) {
                row.add(field.toString());
                field.setLength(0);
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
                if (rows.size() > MAX_ROWS) {
                    throw new IllegalArgumentException("The file has too many rows (more than " + MAX_ROWS + ")");
                }
            } else {
                field.append(ch);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }

    private static char detectDelimiter(String text) {
        String sample = text.length() > 4000 ? text.substring(0, 4000) : text;
        int commas = count(sample, ','), semicolons = count(sample, ';'), tabs = count(sample, '\t');
        if (tabs > commas && tabs >= semicolons) {
            return '\t';
        }
        return semicolons > commas ? ';' : ',';
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    static List<List<String>> readXlsx(byte[] bytes) {
        Map<String, byte[]> parts = new HashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String n = entry.getName();
                if (n.equals("xl/workbook.xml") || n.equals("xl/_rels/workbook.xml.rels")
                        || n.equals("xl/sharedStrings.xml") || n.startsWith("xl/worksheets/sheet")) {
                    byte[] data = readLimited(zip, MAX_UNZIPPED_BYTES - total);
                    total += data.length;
                    parts.put(n, data);
                }
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("This is not a valid .xlsx file. Save it again as .xlsx or .csv and upload it.");
        }
        String sheetPath = firstSheetPath(parts);
        if (sheetPath == null || !parts.containsKey(sheetPath)) {
            throw new IllegalArgumentException("No sheet found in the Excel file");
        }
        try {
            List<String> shared = parts.containsKey("xl/sharedStrings.xml")
                    ? readSharedStrings(parts.get("xl/sharedStrings.xml")) : List.of();
            return readSheet(parts.get(sheetPath), shared);
        } catch (XMLStreamException e) {
            throw new IllegalArgumentException("The Excel file could not be read. Save it again as .xlsx or .csv and upload it.");
        }
    }

    private static byte[] readLimited(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
            if (out.size() > limit) {
                throw new IllegalArgumentException("The Excel file is too large");
            }
        }
        return out.toByteArray();
    }

    private static String firstSheetPath(Map<String, byte[]> parts) {
        try {
            String firstRelId = null;
            if (parts.containsKey("xl/workbook.xml")) {
                XMLStreamReader r = xml(parts.get("xl/workbook.xml"));
                while (r.hasNext() && firstRelId == null) {
                    if (r.next() == XMLStreamConstants.START_ELEMENT && r.getLocalName().equals("sheet")) {
                        for (int i = 0; i < r.getAttributeCount(); i++) {
                            if (r.getAttributeLocalName(i).equals("id")) {
                                firstRelId = r.getAttributeValue(i);
                            }
                        }
                    }
                }
            }
            if (firstRelId != null && parts.containsKey("xl/_rels/workbook.xml.rels")) {
                XMLStreamReader r = xml(parts.get("xl/_rels/workbook.xml.rels"));
                while (r.hasNext()) {
                    if (r.next() == XMLStreamConstants.START_ELEMENT && r.getLocalName().equals("Relationship")
                            && firstRelId.equals(r.getAttributeValue(null, "Id"))) {
                        String target = r.getAttributeValue(null, "Target");
                        if (target.startsWith("/")) {
                            return target.substring(1);
                        }
                        return target.startsWith("xl/") ? target : "xl/" + target;
                    }
                }
            }
        } catch (XMLStreamException e) {
            // fall back to sheet1
        }
        return parts.containsKey("xl/worksheets/sheet1.xml") ? "xl/worksheets/sheet1.xml"
                : parts.keySet().stream().filter(k -> k.startsWith("xl/worksheets/sheet")).sorted().findFirst().orElse(null);
    }

    private static List<String> readSharedStrings(byte[] data) throws XMLStreamException {
        List<String> strings = new ArrayList<>();
        XMLStreamReader r = xml(data);
        StringBuilder current = null;
        boolean inText = false;
        boolean inPhonetic = false;
        while (r.hasNext()) {
            int event = r.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (r.getLocalName()) {
                    case "si" -> current = new StringBuilder();
                    case "rPh" -> inPhonetic = true;
                    case "t" -> inText = !inPhonetic;
                    default -> { }
                }
            } else if (event == XMLStreamConstants.CHARACTERS && inText && current != null) {
                current.append(r.getText());
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                switch (r.getLocalName()) {
                    case "si" -> {
                        strings.add(current == null ? "" : current.toString());
                        current = null;
                    }
                    case "rPh" -> inPhonetic = false;
                    case "t" -> inText = false;
                    default -> { }
                }
            }
        }
        return strings;
    }

    private static List<List<String>> readSheet(byte[] data, List<String> shared) throws XMLStreamException {
        List<List<String>> rows = new ArrayList<>();
        XMLStreamReader r = xml(data);
        List<String> row = null;
        String type = null;
        int col = -1;
        StringBuilder value = new StringBuilder();
        boolean inValue = false;
        while (r.hasNext()) {
            int event = r.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (r.getLocalName()) {
                    case "row" -> {
                        row = new ArrayList<>();
                        String rowNumber = r.getAttributeValue(null, "r");
                        if (rowNumber != null) {   // keep empty rows so row positions stay right
                            int wanted = Integer.parseInt(rowNumber) - 1;
                            while (rows.size() < wanted && rows.size() < MAX_ROWS) {
                                rows.add(new ArrayList<>());
                            }
                        }
                        if (rows.size() > MAX_ROWS) {
                            throw new IllegalArgumentException("The file has too many rows (more than " + MAX_ROWS + ")");
                        }
                    }
                    case "c" -> {
                        type = r.getAttributeValue(null, "t");
                        String ref = r.getAttributeValue(null, "r");
                        col = ref != null ? columnIndex(ref) : (row == null ? 0 : row.size());
                        value.setLength(0);
                    }
                    case "v", "t" -> inValue = true;
                    default -> { }
                }
            } else if (event == XMLStreamConstants.CHARACTERS && inValue) {
                value.append(r.getText());
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                switch (r.getLocalName()) {
                    case "v", "t" -> inValue = false;
                    case "c" -> {
                        if (row != null && col >= 0 && col < 200) {
                            String text = value.toString();
                            if ("s".equals(type)) {
                                try {
                                    int index = Integer.parseInt(text.trim());
                                    text = index >= 0 && index < shared.size() ? shared.get(index) : "";
                                } catch (NumberFormatException e) {
                                    text = "";
                                }
                            }
                            while (row.size() <= col) {
                                row.add("");
                            }
                            row.set(col, text);
                        }
                    }
                    case "row" -> {
                        if (row != null) {
                            rows.add(row);
                        }
                        row = null;
                    }
                    default -> { }
                }
            }
        }
        return rows;
    }

    private static int columnIndex(String cellRef) {
        int index = 0;
        for (int i = 0; i < cellRef.length(); i++) {
            char ch = Character.toUpperCase(cellRef.charAt(i));
            if (ch < 'A' || ch > 'Z') {
                break;
            }
            index = index * 26 + (ch - 'A' + 1);
        }
        return index - 1;
    }

    private static XMLStreamReader xml(byte[] data) throws XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory.createXMLStreamReader(new ByteArrayInputStream(data));
    }
}