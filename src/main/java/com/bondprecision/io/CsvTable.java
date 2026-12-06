package com.bondprecision.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Minimal strict CSV: UTF-8, comma-separated, header row, no quoted fields. Columns are found by
 * header name (case-insensitive), so column order is free and extra columns are ignored. Blank
 * lines and lines starting with '#' are skipped.
 */
public final class CsvTable {

    public record Row(int line, String[] fields, String error) {
    }

    private final Path source;
    private final Map<String, Integer> columns;
    private final List<Row> rows;

    private CsvTable(Path source, Map<String, Integer> columns, List<Row> rows) {
        this.source = source;
        this.columns = columns;
        this.rows = rows;
    }

    public static CsvTable read(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        Map<String, Integer> columns = null;
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            if (i == 0 && raw.startsWith("﻿")) {
                raw = raw.substring(1);   // tolerate a UTF-8 byte-order mark
            }
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (columns == null) {
                columns = header(path, line);
                continue;
            }
            int lineNo = i + 1;
            if (line.indexOf('"') >= 0) {
                rows.add(new Row(lineNo, new String[0], "quoted fields are not supported"));
                continue;
            }
            String[] fields = line.split(",", -1);
            if (fields.length != columns.size()) {
                rows.add(new Row(lineNo, fields, "expected " + columns.size() + " fields but found " + fields.length));
                continue;
            }
            for (int k = 0; k < fields.length; k++) {
                fields[k] = fields[k].strip();
            }
            rows.add(new Row(lineNo, fields, null));
        }
        if (columns == null) {
            throw new InputFormatException(path + ": missing header row");
        }
        return new CsvTable(path, columns, List.copyOf(rows));
    }

    private static Map<String, Integer> header(Path path, String line) {
        String[] names = line.split(",", -1);
        Map<String, Integer> map = new HashMap<>();
        for (int k = 0; k < names.length; k++) {
            String name = names[k].strip().toLowerCase(Locale.ROOT);
            if (map.put(name, k) != null) {
                throw new InputFormatException(path + ": duplicate column '" + name + "'");
            }
        }
        return map;
    }

    public void requireColumns(String... names) {
        for (String n : names) {
            if (!columns.containsKey(n)) {
                throw new InputFormatException(source + ": missing required column '" + n + "'");
            }
        }
    }

    public boolean hasColumn(String name) {
        return columns.containsKey(name);
    }

    /** Field value; "" when the optional column is absent. */
    public String get(Row row, String column) {
        Integer idx = columns.get(column);
        return idx == null ? "" : row.fields()[idx];
    }

    public List<Row> rows() {
        return rows;
    }

    /** Fatal, file-level input problem (as opposed to a rejectable row). */
    public static final class InputFormatException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public InputFormatException(String message) {
            super(message);
        }
    }
}
