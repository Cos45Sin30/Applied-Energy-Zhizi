package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.ae.DispatcherProgramCodec;
import cn.blockforge.zhizi.item.DispatchCardItem;
import cn.blockforge.zhizi.logic.JsonProgramCodec;
import cn.blockforge.zhizi.logic.Program;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Versioned copy format. Uses the same typed program fields as the dispatcher. */
public final class DispatchCode {
    private DispatchCode() {}

    public static final int MAX_BYTES = 512 * 1024;
    static final int PAGE_BYTES = 12 * 1024;
    private static final int CHUNK_LENGTH = 1024;
    private static final com.google.gson.Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    static byte[] write(JsonProgramCodec codec, Program program, String panelName,
            List<DispatchCardItem.Content> cards, JsonObject devices, JsonObject sfm, JsonArray upgrades,
            boolean legacyProgramming) {
        var root = new JsonObject();
        root.addProperty("format", "zhizi:dispatch");
        root.addProperty("version", 1);
        root.addProperty("panelName", panelName);
        root.addProperty("legacyProgramming", legacyProgramming);
        var programJson = JsonParser.parseString(new String(new DispatcherProgramCodec(codec).encode(program),
            StandardCharsets.UTF_8)).getAsJsonObject();
        // This document describes settings. Approval and repository revision belong to the originating server.
        programJson.remove("mainStorageApproved");
        programJson.remove("cellProgrammer");
        programJson.remove("revision");
        root.add("program", programJson);
        var cardCodec = new ManagementCommandCodec(codec);
        var cardList = new JsonArray();
        cards.stream().sorted(Comparator.comparing(DispatchCardItem.Content::id)).forEach(card -> {
            var entry = new JsonObject();
            if (card.variable() != null) entry.add("variable", cardCodec.encodeVariable(card.variable()));
            else entry.add("rule", cardCodec.encodeRule(card.rule()));
            cardList.add(entry);
        });
        root.add("cards", cardList);
        root.add("devices", devices);
        root.add("sfm", sfm);
        root.add("breakUpgrades", upgrades);
        byte[] bytes = (PRETTY.toJson(root) + "\n").getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) bytes = root.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("CODE_TOO_LARGE");
        return bytes;
    }

    static JsonObject page(UUID downloadId, byte[] code, int offset) {
        if (offset < 0 || offset >= code.length || offset % PAGE_BYTES != 0)
            throw new IllegalArgumentException("INVALID_CODE_PAGE");
        int length = Math.min(PAGE_BYTES, code.length - offset);
        var chunk = java.util.Arrays.copyOfRange(code, offset, offset + length);
        String encoded = Base64.getEncoder().encodeToString(chunk);
        var pieces = new JsonArray();
        for (int index = 0; index < encoded.length(); index += CHUNK_LENGTH)
            pieces.add(encoded.substring(index, Math.min(index + CHUNK_LENGTH, encoded.length())));
        var details = new JsonObject();
        details.addProperty("download", downloadId.toString());
        details.addProperty("bytes", code.length);
        details.add("data", pieces);
        return details;
    }

    public static final class Download {
        private final ByteArrayOutputStream code = new ByteArrayOutputStream();
        private UUID id;
        private int total;

        public UUID id() { return id; }

        public int offset() { return code.size(); }

        /** Returns clipboard text only after every page has passed validation. */
        public String accept(ManagementSnapshot snapshot) {
            var details = snapshot.details();
            UUID download = BoundedManagementJson.uuid(details, "download");
            int advertised = BoundedManagementJson.integer(details, "bytes");
            if (advertised < 1 || advertised > MAX_BYTES || snapshot.offset() != offset()
                || id != null && (!id.equals(download) || advertised != total))
                throw new IllegalArgumentException("INVALID_CODE_PAGE");
            var pieces = details.getAsJsonArray("data");
            if (pieces == null || pieces.size() > PAGE_BYTES * 4 / 3 / CHUNK_LENGTH)
                throw new IllegalArgumentException("INVALID_CODE_PAGE");
            var encoded = new StringBuilder();
            for (var piece : pieces) {
                if (!piece.isJsonPrimitive() || !piece.getAsJsonPrimitive().isString() || piece.getAsString().length() > CHUNK_LENGTH)
                    throw new IllegalArgumentException("INVALID_CODE_PAGE");
                encoded.append(piece.getAsString());
            }
            byte[] page = Base64.getDecoder().decode(encoded.toString());
            if (offset() >= advertised || page.length != Math.min(PAGE_BYTES, advertised - offset()))
                throw new IllegalArgumentException("INVALID_CODE_PAGE");
            code.writeBytes(page);
            id = download;
            total = advertised;
            return offset() == total ? code.toString(StandardCharsets.UTF_8) : null;
        }
    }
}
