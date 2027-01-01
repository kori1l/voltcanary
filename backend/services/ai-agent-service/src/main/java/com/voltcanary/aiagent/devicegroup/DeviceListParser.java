package com.voltcanary.aiagent.devicegroup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Reads delimited rows from the exact user message. Column meaning is supplied, values are not. */
final class DeviceListParser {

    static final int MAX_ROWS = 50;
    private static final int MINIMUM_CELLS = 2;
    private static final int FIRST_ROW_NUMBER = 1;
    private static final char QUOTE = '"';
    private static final char[] DELIMITERS = { '\t', ';', '|', ',' };
    private static final String SENTENCE_END = ".:!?…";

    private DeviceListParser() {}

    static List<DeviceGroupRow> parse(
        String message,
        List<DeviceGroupColumn> columns,
        boolean header
    ) {
        if (columns.size() < MINIMUM_CELLS) {
            return List.of();
        }
        List<List<String>> best = List.of();
        long bestMatches = 0;
        for (char delimiter : DELIMITERS) {
            var lines = lines(message, delimiter, columns.size());
            long matches = lines
                .stream()
                .filter(cells -> cells.size() == columns.size())
                .count();
            if (matches > bestMatches) {
                best = lines;
                bestMatches = matches;
            }
        }
        var rows = new ArrayList<DeviceGroupRow>();
        for (var cells : header && !best.isEmpty() ? best.subList(1, best.size()) : best) {
            var values = new LinkedHashMap<String, String>();
            for (int index = 0; index < Math.min(cells.size(), columns.size()); index++) {
                var column = columns.get(index);
                if (column != DeviceGroupColumn.IGNORED) {
                    values.put(column.wireValue(), cells.get(index));
                }
            }
            rows.add(
                new DeviceGroupRow(
                    rows.size() + FIRST_ROW_NUMBER,
                    values,
                    cells.size() > columns.size(),
                    false
                )
            );
        }
        return List.copyOf(rows);
    }

    private static List<List<String>> lines(String message, char delimiter, int columnCount) {
        var result = new ArrayList<List<String>>();
        for (String line : message.split("\\R")) {
            var cells = cells(line, delimiter);
            if (cells.size() < MINIMUM_CELLS) {
                continue;
            }
            // An introductory sentence can contain the delimiter. Other odd rows stay visible.
            if (result.isEmpty() && cells.size() != columnCount && endsSentence(line)) {
                continue;
            }
            result.add(cells);
        }
        return result;
    }

    private static boolean endsSentence(String line) {
        String text = line.strip();
        return !text.isEmpty() && SENTENCE_END.indexOf(text.charAt(text.length() - 1)) >= 0;
    }

    private static List<String> cells(String line, char delimiter) {
        var cells = new ArrayList<String>();
        var cell = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < line.length(); index++) {
            char current = line.charAt(index);
            if (quoted && current == QUOTE) {
                boolean escaped = index + 1 < line.length() && line.charAt(index + 1) == QUOTE;
                if (escaped) {
                    cell.append(QUOTE);
                    index++;
                } else {
                    quoted = false;
                }
            } else if (!quoted && current == QUOTE && cell.toString().isBlank()) {
                quoted = true;
            } else if (!quoted && current == delimiter) {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else {
                cell.append(current);
            }
        }
        cells.add(cell.toString().strip());
        return cells;
    }
}
