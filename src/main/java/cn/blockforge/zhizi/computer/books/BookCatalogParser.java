package cn.blockforge.zhizi.computer.books;

import com.google.gson.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.function.Predicate;

/** Pure, bounded implementation of the explicitly registered nine-column catalog schema. */
public final class BookCatalogParser {
    public static final int MAX_BYTES = 2 * 1024 * 1024, MAX_BOOKS = 4096;
    public record Crop(int x, int y, int width, int height) {}
    public record Adapter(String provider, String modId, String catalog, String assets, String itemNamespace,
            String typePrefix, String itemModel, String coverTextureField, Crop crop, int coverSize) {}
    public record Descriptor(String item, String type, String nameKey, String title, String subject,
            String tier, String series, String model, String textureField, Crop crop, int coverSize) {}
    public record Catalog(Map<String, Descriptor> books, List<String> diagnostics) {
        public Catalog { books = Map.copyOf(books); diagnostics = List.copyOf(diagnostics); }
    }
    private BookCatalogParser() {}
    public static String text(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("book resource byte bound");
        try { return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString(); }
        catch (CharacterCodingException e) { throw new IllegalArgumentException("book resource UTF-8", e); }
    }
    public static int integer(JsonObject o, String key, int min, int max) {
        var v = o.get(key);
        if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()
                || !v.getAsString().matches("-?[0-9]+")) throw new IllegalArgumentException("integer " + key);
        int n;
        try { n = Integer.parseInt(v.getAsString()); } catch (NumberFormatException e) { throw new IllegalArgumentException(key, e); }
        if (n < min || n > max) throw new IllegalArgumentException("bound " + key); return n;
    }
    public static String string(JsonObject o, String key) {
        var v = o.get(key);
        if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("string " + key);
        String s = v.getAsString(); if (s.isEmpty() || s.length() > 512) throw new IllegalArgumentException("text bound " + key); return s;
    }
    public static String resource(String s) {
        if (s.length() > 240 || !s.matches("[a-z0-9_.-]+:[a-z0-9/._-]+") || s.contains("..")) throw new IllegalArgumentException("resource id"); return s;
    }
    public static Adapter adapter(byte[] bytes) {
        var o = JsonParser.parseString(text(bytes)).getAsJsonObject(); integer(o, "schema", 1, 1);
        if (!string(o, "provider").equals("limitism_catalog_v1") || !string(o, "componentPolicy").equals("registry_identity")
                || !o.has("acceptAllTiers") || !o.get("acceptAllTiers").getAsBoolean()) throw new IllegalArgumentException("unsupported adapter schema/policy");
        String mod = string(o, "modId"), ns = string(o, "itemNamespace"), model = string(o, "itemModel");
        if (!mod.matches("[a-z0-9_]{1,64}") || !ns.matches("[a-z0-9_.-]{1,64}")
                || model.indexOf("{id}") != model.lastIndexOf("{id}") || !model.contains("{id}")) throw new IllegalArgumentException("adapter namespace/model");
        resource(model.replace("{id}", "sample"));
        String prefix = string(o, "typePrefix"); resource(prefix + "sample"); if (!prefix.endsWith("/")) throw new IllegalArgumentException("type prefix");
        var c = o.getAsJsonObject("motifCrop"); int size = integer(o, "coverSize", 16, 1024);
        var crop = new Crop(integer(c,"x",0,size), integer(c,"y",0,size), integer(c,"width",1,size), integer(c,"height",1,size));
        if (crop.x()+crop.width()>size || crop.y()+crop.height()>size || crop.width() == size || crop.height() == size)
            throw new IllegalArgumentException("motif must exclude cover edges");
        String field = string(o,"coverTextureField"); if (!field.matches("[a-z0-9_]{1,32}")) throw new IllegalArgumentException("texture field");
        return new Adapter("limitism_catalog_v1",mod,resource(string(o,"catalog")),resource(string(o,"assets")),ns,prefix,model,field,crop,size);
    }
    public static Catalog parse(Adapter a, byte[] tsv, byte[] assetBytes, Predicate<String> registry) {
        var assets = JsonParser.parseString(text(assetBytes)).getAsJsonObject();
        integer(assets,"size",a.coverSize(),a.coverSize());
        if (!assets.has("registered") || !assets.get("registered").getAsBoolean()) throw new IllegalArgumentException("catalog assets registration");
        var rows = assets.getAsJsonArray("books"); if (rows == null || rows.size() > MAX_BOOKS) throw new IllegalArgumentException("assets book bound");
        var motifs = new HashMap<String,String>();
        for (var element : rows) {
            var row = element.getAsJsonObject(); String id = string(row,"id"), subject = string(row,"subject");
            if (!id.matches("[a-z0-9_]{1,96}") || !string(row,"motif").matches("[a-z0-9_]{1,64}") || motifs.put(id,subject) != null)
                throw new IllegalArgumentException("malformed/duplicate motif");
        }
        var out = new LinkedHashMap<String,Descriptor>(); var seen = new HashSet<String>(); var diagnostics = new ArrayList<String>();
        String source = text(tsv); String[] lines = source.split("\\R",-1);
        if (lines.length > MAX_BOOKS + 64 || !lines[0].equals("# code\tid\ttitle\tsubject\ttier\tseries\tstage\trole\tjoint_engineering"))
            throw new IllegalArgumentException("catalog schema/header/bound");
        for (int n=1;n<lines.length;n++) {
            String line = lines[n]; if (line.isBlank()) continue;
            if (line.length()>4096) throw new IllegalArgumentException("catalog row bound");
            var c = line.split("\t",-1);
            if (c.length != 9 || !c[1].matches("[a-z0-9_]{1,96}") || !seen.add(c[1]) || c[0].isBlank()
                    || c[2].isBlank() || c[2].length()>256 || Arrays.stream(c).anyMatch(v -> v.length()>512)
                    || !Set.of("MATH","PHYSICS","ENGINEERING","BIOLOGY","PHILOSOPHY","CRYPTOGRAPHY","INFORMATION_THEORY").contains(c[3])
                    || !Set.of("0","1","2","3").contains(c[4])
                    || !Set.of("true","false").contains(c[8]) || !c[3].equals(motifs.get(c[1])))
                throw new IllegalArgumentException("catalog row " + (n+1));
            String item = resource(a.itemNamespace()+":"+c[1]);
            if (!registry.test(item)) { diagnostics.add("missing registered item " + item); continue; }
            var d = new Descriptor(item,resource(a.typePrefix()+c[1]),"item."+a.itemNamespace()+"."+c[1],c[2],c[3],c[4],c[5],
                    resource(a.itemModel().replace("{id}",c[1])),a.coverTextureField(),a.crop(),a.coverSize());
            out.put(item,d);
        }
        if (seen.size()>MAX_BOOKS) throw new IllegalArgumentException("catalog book bound");
        return new Catalog(out,diagnostics);
    }
}
