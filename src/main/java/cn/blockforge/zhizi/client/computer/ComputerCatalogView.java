package cn.blockforge.zhizi.client.computer;

import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;

/** Keeps already received catalog slots when the visible row moves or the server confirms an edit. */
final class ComputerCatalogView {
    private final Map<Integer, JsonObject> entries = new HashMap<>();
    private long revision = -1;
    private long definitions = -1;
    private String search = "";
    private int size;
    private int row;

    void clear() {
        entries.clear();
        revision = -1;
        definitions = -1;
        search = "";
        size = 0;
        row = 0;
    }

    boolean accept(JsonObject view, int columns, int visibleRows) {
        long nextRevision = view.get("revision").getAsLong();
        long nextDefinitions = view.get("definitionEpoch").getAsLong();
        String nextSearch = view.get("catalogSearch").getAsString();
        int offset = view.get("catalogOffset").getAsInt();
        boolean reset = nextRevision != revision || nextDefinitions != definitions || !nextSearch.equals(search);
        if (reset) {
            entries.clear();
            if (!nextSearch.equals(search) || revision < 0) row = 0;
        }
        revision = nextRevision;
        definitions = nextDefinitions;
        search = nextSearch;
        size = view.get("catalogSize").getAsInt();
        moveTo(row, columns, visibleRows);
        int index = offset;
        for (var element : view.getAsJsonArray("rows")) entries.put(index++, element.getAsJsonObject());
        return reset;
    }

    int row() { return row; }
    String search() { return search; }

    int maxRow(int columns, int visibleRows) {
        return Math.max(0, (size + columns - 1) / columns - visibleRows);
    }

    boolean moveTo(int next, int columns, int visibleRows) {
        int current = row;
        row = Math.clamp(next, 0, maxRow(columns, visibleRows));
        return current != row;
    }

    JsonObject at(int cell, int columns) { return entries.get(row * columns + cell); }

    String missingCursor(int columns, int visibleRows) {
        int start = row * columns;
        int end = Math.min(size, start + columns * visibleRows);
        for (int index = start; index < end; index++) {
            if (!entries.containsKey(index)) return revision + ":" + index;
        }
        return "";
    }
}
