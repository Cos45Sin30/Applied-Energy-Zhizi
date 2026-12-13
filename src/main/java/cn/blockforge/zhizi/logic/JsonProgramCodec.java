package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.access.EndpointRef;
import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Schema-1 JSON bytes. All input bounds are checked before recursive IR construction. */
public final class JsonProgramCodec implements ProgramCodec {
    public static final int MAX_BYTES = 65536, MAX_STRING = 1024, MAX_JSON_DEPTH = 96;
    public interface KeyCodec {
        JsonElement encode(ValueType type, Object key);
        Object decode(ValueType type, JsonElement data);
    }
    private final KeyCodec keys;
    public JsonProgramCodec() { this(null); }
    public JsonProgramCodec(KeyCodec keys) { this.keys = keys; }
    private static final class Invalid extends RuntimeException {
        final String path, code;
        Invalid(String path, String code) { super(code + " at " + path); this.path = path; this.code = code; }
    }
    private static Invalid invalid(String path, String code) { return new Invalid(path, code); }
    private static Program.Trigger trigger(JsonObject object,String path){
        String value=string(object,"trigger",path);
        try{return Program.Trigger.valueOf(value);}catch(IllegalArgumentException invalid){throw invalid(path+".trigger","INVALID_TRIGGER");}
    }
    @Override public byte[] encode(Program p) { return encode(p, false); }

    public byte[] encode(Program p, boolean approveMainStorage) {
        return encode(p, approveMainStorage, false);
    }

    public byte[] encode(Program p, boolean approveMainStorage, boolean cellProgrammer) {
        try {
            if (p.schemaVersion() != 1) throw invalid("schemaVersion", "UNSUPPORTED_SCHEMA");
            if (p.variables().size() > 64 || p.rules().size() > 64) throw invalid("program", "LIST_LIMIT");
            JsonObject root = new JsonObject(); root.addProperty("schemaVersion", 1);
            if (approveMainStorage) root.addProperty("mainStorageApproved", true);
            if (cellProgrammer) root.addProperty("cellProgrammer", true);
            root.addProperty("programId", p.programId().toString()); root.addProperty("revision", p.revision()); root.addProperty("enabled", p.enabled());
            JsonArray vars = new JsonArray(), rules = new JsonArray(); int[] count = {0};
            for (var v : p.variables()) {
                JsonObject o = new JsonObject(); o.addProperty("id", v.id().toString()); o.addProperty("name", bounded(v.name(), "variables.name"));
                o.addProperty("type", v.type().name()); o.add("definition", encodeExpression(v.definition(), 1, count)); vars.add(o);
            }
            for (var r : p.rules()) {
                if (r.actions().size() > 16) throw invalid("rules.actions", "ACTION_LIMIT");
                JsonObject o = new JsonObject(); o.addProperty("id", r.id().toString()); o.addProperty("name", bounded(r.name(), "rules.name"));
                o.addProperty("enabled", r.enabled()); o.addProperty("priority", r.priority()); o.addProperty("intervalTicks", r.intervalTicks());
                o.addProperty("trigger",r.trigger().name());
                o.add("condition", encodeExpression(r.condition(), 1, count)); JsonArray actions = new JsonArray();
                for (var a : r.actions()) actions.add(encodeAction(a, count));
                o.add("actions", actions); rules.add(o);
            }
            root.add("variables", vars); root.add("rules", rules);
            if (!p.workspace().equals(DispatchWorkspace.EMPTY)) root.add("workspace", encodeWorkspace(p.workspace()));
            // Validate the emitted representation too, including native component data bounds.
            String json = root.toString();
            if (json.length() > MAX_BYTES) throw invalid("program", "BYTE_LIMIT");
            byte[] bytes;
            try {
                var buffer=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(json));
                bytes=new byte[buffer.remaining()];buffer.get(bytes);
            } catch(CharacterCodingException failure) {throw invalid("program","INVALID_UNICODE");}
            if (bytes.length > MAX_BYTES) throw invalid("program", "BYTE_LIMIT");
            scan(json);
            return bytes;
        } catch (Invalid e) { throw new IllegalArgumentException(e.getMessage(), e); }
    }
    @Override public Decoded decode(byte[] bytes) { return decode(bytes, null); }

    public Decoded decode(byte[] bytes, java.util.function.Predicate<Program> usesMainStorage) {
        return decode(bytes, usesMainStorage, false);
    }

    public Decoded decode(byte[] bytes, java.util.function.Predicate<Program> usesMainStorage, boolean migrateCellProgrammer) {
        Objects.requireNonNull(bytes);
        if (bytes.length > MAX_BYTES) return failed(bytes, "program", "BYTE_LIMIT");
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            scan(text);
            JsonElement parsed;
            try (JsonReader reader = new JsonReader(new StringReader(text))) {
                reader.setLenient(false);
                parsed = read(reader, 0, new int[]{0});
                if (reader.peek() != JsonToken.END_DOCUMENT) throw invalid("program", "MALFORMED_JSON");
            }
            JsonObject root = object(parsed, "program");
            boolean approved = false;
            if (usesMainStorage != null && root.has("mainStorageApproved")) {
                approved = bool(root, "mainStorageApproved", "program");
                root.remove("mainStorageApproved");
            }
            boolean cellProgrammer = root.has("cellProgrammer") && bool(root, "cellProgrammer", "program");
            root.remove("cellProgrammer");
            int schema = integer(root, "schemaVersion", "schemaVersion");
            if (schema != 1) throw invalid("schemaVersion", "UNSUPPORTED_SCHEMA");
            if (!root.has("workspace")) root.add("workspace", new JsonObject());
            fields(root, "program", "schemaVersion", "programId", "revision", "enabled", "variables", "rules", "workspace");
            JsonArray variables = array(root, "variables", 64, "variables"), rules = array(root, "rules", 64, "rules");
            var workspace = decodeWorkspace(object(root.get("workspace"), "workspace"));
            boolean migrated = migrateCellProgrammer && !cellProgrammer
                && (!variables.isEmpty() || !rules.isEmpty() || !workspace.placements().isEmpty());
            boolean enabled = bool(root, "enabled", "program");
            if (migrated) {
                var channels = new HashMap<>(workspace.channels());
                for (var rule : rules) {
                    var source = object(rule, "rules");
                    if (!array(source, "actions", 16, "rules.actions").isEmpty()) continue;
                    var placement = workspace.placements().get(uuid(source, "id", "rules"));
                    if (placement == null || !workspace.ports().containsKey(placement)) continue;
                    var channel = workspace.channel(placement.channel());
                    channels.put(placement.channel(), new DispatchWorkspace.Channel(channel.name(), false, channel.kind()));
                }
                workspace = new DispatchWorkspace(channels, Map.of(), workspace.ports(), workspace.devices());
                if (workspace.ports().isEmpty() && (!variables.isEmpty() || !rules.isEmpty())) enabled = false;
                variables = new JsonArray();
                rules = new JsonArray();
            }
            List<Program.Variable> vs = new ArrayList<>(variables.size()); List<Program.Rule> rs = new ArrayList<>(rules.size()); int[] count = {0};
            for (int i = 0; i < variables.size(); i++) {
                String path = "variables[" + i + "]"; var o = object(variables.get(i), path);
                fields(o, path, "id", "name", "type", "definition");
                vs.add(new Program.Variable(uuid(o, "id", path), string(o, "name", path), type(o, "type", path),
                    expression(required(o, "definition", path), path + ".definition", 1, count)));
            }
            for (int i = 0; i < rules.size(); i++) {
                String path = "rules[" + i + "]"; var o = object(rules.get(i), path);
                if(!o.has("trigger"))o.addProperty("trigger","LEVEL");
                fields(o, path, "id", "name", "enabled", "priority", "intervalTicks", "condition", "actions","trigger");
                JsonArray actions = array(o, "actions", 16, path + ".actions"); List<Program.Action> as = new ArrayList<>(actions.size());
                for (int a = 0; a < actions.size(); a++) as.add(action(actions.get(a), path + ".actions[" + a + "]", count));
                rs.add(new Program.Rule(uuid(o, "id", path), string(o, "name", path), bool(o, "enabled", path), integer(o, "priority", path),
                    integer(o, "intervalTicks", path), expression(required(o, "condition", path), path + ".condition", 1, count), as,trigger(o,path)));
            }
            Program p = new Program(schema, uuid(root, "programId", "program"), longNumber(root, "revision", "program"),
                enabled, vs, rs, workspace);
            if (p.revision() < 0) throw invalid("revision", "INVALID_REVISION");
            if (!approved && usesMainStorage != null && p.enabled() && usesMainStorage.test(p)) {
                p = new Program(p.schemaVersion(), p.programId(), p.revision(), false, p.variables(), p.rules(), p.workspace());
            }
            return new Decoded(new EvalResult.Known<>(p), bytes, migrated);
        } catch (Invalid e) { return failed(bytes, e.path, e.code); }
        catch (CharacterCodingException malformed) { return failed(bytes, "program", "INVALID_UTF8"); }
        catch (IOException | IllegalArgumentException | IllegalStateException malformed) { return failed(bytes, "program", "MALFORMED_JSON"); }
    }
    private JsonObject encodeWorkspace(DispatchWorkspace workspace) {
        var result = new JsonObject();
        var channels = new JsonArray();
        var placements = new JsonArray();
        new TreeMap<>(workspace.channels()).forEach((number, channel) -> {
            var entry = new JsonObject();
            entry.addProperty("channel", number);
            entry.addProperty("name", channel.name());
            entry.addProperty("enabled", channel.enabled());
            if (channel.kind() != null) entry.addProperty("kind", channel.kind().name());
            if (channel.orderedOutputs()) entry.addProperty("orderedOutputs", true);
            if (channel.interval() != Program.DEFAULT_INTERVAL_TICKS) entry.addProperty("interval", channel.interval());
            if (channel.unit() != 1) entry.addProperty("unit", channel.unit());
            channels.add(entry);
        });
        new TreeMap<>(workspace.placements()).forEach((id, placement) -> {
            var entry = new JsonObject();
            entry.addProperty("id", id.toString());
            entry.addProperty("channel", placement.channel());
            if (placement.endpointId() != null) {
                entry.addProperty("endpoint", placement.endpointId().toString());
                entry.addProperty("face", placement.face());
            }
            placements.add(entry);
        });
        result.add("channels", channels);
        result.add("placements", placements);
        var ports = new JsonArray();
        workspace.ports().entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().toString())).forEach(e -> {
            var cell = e.getKey();
            var entry = encodePort(e.getValue());
            entry.addProperty("channel", cell.channel());
            entry.addProperty("endpoint", cell.endpointId().toString());
            entry.addProperty("face", cell.face());
            ports.add(entry);
        });
        var devices = new JsonArray();
        new TreeMap<>(workspace.devices()).forEach((id, directions) -> {
            var entry = new JsonObject();
            entry.addProperty("endpoint", id.toString());
            entry.addProperty("defaultFace", directions.defaultFace());
            var faces = new JsonArray();
            directions.addedFaces().stream().sorted().forEach(faces::add);
            entry.add("addedFaces", faces);
            devices.add(entry);
        });
        result.add("ports", ports);
        result.add("devices", devices);
        if (!workspace.logic().isEmpty()) {
            var logic = new JsonArray();
            workspace.logic().entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().toString())).forEach(e -> {
                var cell = encodeCell(e.getKey());
                cell.add("setting", encodeLogic(e.getValue()));
                logic.add(cell);
            });
            result.add("logic", logic);
        }
        return result;
    }

    private static JsonObject encodeCell(DispatchWorkspace.Placement cell) {
        var json = new JsonObject();
        json.addProperty("channel", cell.channel());
        json.addProperty("endpoint", cell.endpointId().toString());
        json.addProperty("face", cell.face());
        return json;
    }

    private static DispatchWorkspace.Placement decodeCell(JsonObject cell) {
        return new DispatchWorkspace.Placement(integer(cell, "channel", "logic"), uuid(cell, "endpoint", "logic"),
            string(cell, "face", "logic"));
    }

    public JsonObject encodeLogic(LogicChannel.Setting setting) {
        var json = new JsonObject();
        json.addProperty("mode", setting.mode().name());
        if (setting instanceof LogicChannel.Supply supply) {
            json.add("filter", encodeFilter(supply.items()));
            if (!supply.fluids().empty()) json.add("fluids", encodeFilter(supply.fluids()));
        } else if (setting instanceof LogicChannel.Trigger trigger) {
            if (trigger.source() != null) json.add("source", encodeCell(trigger.source()));
            json.addProperty("output", trigger.output().name());
            json.addProperty("resourceChannel", trigger.resourceChannel());
            json.addProperty("amount", trigger.amount());
            json.addProperty("unit", trigger.unit());
            json.addProperty("action", trigger.action().name());
            if (trigger.supply() != null) json.add("supply", encodeCell(trigger.supply()));
            json.addProperty("stop", trigger.stopWhenOccupied());
            if (trigger.redstoneClock()) json.addProperty("redstoneClock", true);
            if (trigger.interval() != -1) json.addProperty("interval", trigger.interval());
            if (trigger.batchSize() != 1) json.addProperty("batchSize", trigger.batchSize());
        } else if (setting instanceof LogicChannel.Detector detector) {
            json.addProperty("test", detector.test().name());
            json.addProperty("resource", detector.resource() == null ? "" : detector.resource().name());
            var marks = new JsonArray();
            detector.marks().forEach(mark -> {
                var entry = new JsonObject();
                encodeMark(entry, mark);
                marks.add(entry);
            });
            json.add("marks", marks);
            var tags = new JsonArray();
            detector.tags().forEach(tags::add);
            json.add("tags", tags);
            json.addProperty("comparison", detector.comparison().name());
            json.addProperty("threshold", detector.threshold());
            if (detector.other() != null) json.add("other", encodeCell(detector.other()));
            if (detector.signal() != null) json.addProperty("signal", detector.signal());
            json.addProperty("logic", detector.logic());
            json.addProperty("ticks", detector.ticks());
        }
        return json;
    }

    public LogicChannel.Setting decodeLogic(JsonObject json) {
        String path = "logic";
        var mode = LogicChannel.Mode.valueOf(string(json, "mode", path));
        if (mode == LogicChannel.Mode.SUPPLY) {
            logicFields(json, List.of("mode", "filter"), "fluids");
            return new LogicChannel.Supply(decodeFilter(json.getAsJsonObject("filter")),
                json.has("fluids") ? decodeFilter(json.getAsJsonObject("fluids")) : ResourceFilter.EMPTY);
        }
        if (mode == LogicChannel.Mode.TRIGGER) {
            logicFields(json, List.of("mode", "output", "resourceChannel", "amount"), "source", "unit", "action", "supply", "stop", "interval", "batchSize", "redstoneClock");
            int channel = integer(json, "resourceChannel", path);
            return new LogicChannel.Trigger(optionalCell(json.get("source")), LogicChannel.Output.valueOf(string(json, "output", path)),
                channel, longNumber(json, "amount", path), json.has("unit") ? longNumber(json, "unit", path) : 1,
                json.has("action") ? LogicChannel.Action.valueOf(string(json, "action", path))
                    : channel == 0 ? LogicChannel.Action.REDSTONE : LogicChannel.Action.CHANNEL,
                optionalCell(json.get("supply")), !json.has("stop") || bool(json, "stop", path),
                json.has("interval") ? integer(json, "interval", path) : -1,
                json.has("batchSize") ? longNumber(json, "batchSize", path) : 1,
                json.has("redstoneClock") && bool(json, "redstoneClock", path));
        }
        logicFields(json, List.of("mode", "test", "resource", "marks", "tags", "comparison", "threshold", "logic", "ticks"),
            "other", "signal");
        var resource = string(json, "resource", path);
        var marks = new ArrayList<ResourceMark>();
        for (var mark : array(json, "marks", 3, path)) {
            var entry = object(mark, path);
            fields(entry, path, "mark");
            marks.add(decodeMark(entry, path));
        }
        var tags = new ArrayList<String>();
        for (var tag : array(json, "tags", 3, path)) {
            if (!tag.isJsonPrimitive() || !tag.getAsJsonPrimitive().isString()) throw invalid(path, "LOGIC_TAG");
            tags.add(tag.getAsString());
        }
        return new LogicChannel.Detector(mode, LogicChannel.Test.valueOf(string(json, "test", path)),
            resource.isEmpty() ? null : ValueType.valueOf(resource), marks, tags,
            LogicChannel.Comparison.valueOf(string(json, "comparison", path)), longNumber(json, "threshold", path),
            optionalCell(json.get("other")), json.has("signal") && !json.get("signal").isJsonNull() ? integer(json, "signal", path) : null,
            bool(json, "logic", path), integer(json, "ticks", path));
    }

    private static void logicFields(JsonObject json, List<String> required, String... optional) {
        var allowed = new HashSet<>(required);
        allowed.addAll(List.of(optional));
        for (String key : json.keySet()) if (!allowed.contains(key)) throw invalid("logic." + key, "UNKNOWN_FIELD");
        for (String key : required) required(json, key, "logic");
    }

    private static DispatchWorkspace.Placement optionalCell(JsonElement value) {
        if (value == null || value.isJsonNull()) return null;
        var cell = object(value, "logic");
        fields(cell, "logic", "channel", "endpoint", "face");
        return decodeCell(cell);
    }

    public JsonObject encodePort(DispatchWorkspace.Port port) {
        var entry = new JsonObject();
        entry.addProperty("mode", port.mode().name());
        entry.addProperty("amount", port.amount());
        entry.addProperty("retain", port.retain());
        entry.addProperty("priority", port.priority());
        if (port.unit() != 1) entry.addProperty("unit", port.unit());
        if (port.signalLevel() != null) entry.addProperty("signalLevel", port.signalLevel());
        if (port.redstoneDispatch()) entry.addProperty("redstoneDispatch", true);
        if (port.route() != null) {
            var link = new JsonObject();
            link.addProperty("block", port.route().block());
            link.addProperty("label", port.route().label());
            link.addProperty("interval", port.route().interval());
            if (port.route().outputLine() != 0) link.addProperty("outputLine", port.route().outputLine());
            if (port.route().sharedInput()) link.addProperty("sharedInput", true);
            if (!port.route().additionalBlocks().isEmpty()) {
                var blocks = new JsonArray();
                port.route().additionalBlocks().forEach(blocks::add);
                link.add("additionalBlocks", blocks);
            }
            entry.add("route", link);
        }
        if (port.card() != null) entry.addProperty("card", port.card().toString());
        if (port.mainInsertLimit() != null) entry.addProperty("mainInsertLimit", port.mainInsertLimit());
        if (port.tagOutput() != null) entry.addProperty("tagOutput", port.tagOutput());
        encodeMark(entry, port.mark());
        if (!port.additional().empty()) entry.add("filters", encodeFilter(port.additional()));
        return entry;
    }

    public DispatchWorkspace.Port decodePort(JsonObject entry) {
        var mode = DispatchWorkspace.IoMode.valueOf(string(entry, "mode", "port"));
        boolean dispatcherSignal = entry.has("redstoneDispatch") ? bool(entry, "redstoneDispatch", "port")
            : entry.has("redstoneChannel") && integer(entry, "redstoneChannel", "port") != 0;
        return new DispatchWorkspace.Port(mode,
            decodeMark(entry, "port"), longNumber(entry, "amount", "port"), longNumber(entry, "retain", "port"),
            integer(entry, "priority", "port"), entry.has("unit") ? longNumber(entry, "unit", "port") : 1,
            entry.has("card") ? uuid(entry, "card", "port") : null,
            entry.has("signalLevel") ? integer(entry, "signalLevel", "port") : null,
            entry.has("filters") ? decodeFilter(entry.getAsJsonObject("filters")) : ResourceFilter.EMPTY,
            dispatcherSignal, entry.has("route") ? decodeRoute(entry.getAsJsonObject("route")) : null,
            entry.has("mainInsertLimit") ? longNumber(entry, "mainInsertLimit", "port") : null,
            entry.has("tagOutput") ? bool(entry, "tagOutput", "port") : null);
    }

    private DispatchWorkspace.RouteLink decodeRoute(JsonObject link) {
        var required = new java.util.ArrayList<>(List.of("block", "label", "interval"));
        if (link.has("outputLine")) required.add("outputLine");
        if (link.has("sharedInput")) required.add("sharedInput");
        var additional = new ArrayList<Integer>();
        if (link.has("additionalBlocks")) {
            required.add("additionalBlocks");
            for (var value : array(link, "additionalBlocks", 99, "port.route")) {
                var row = new JsonObject();
                row.add("block", value);
                additional.add(integer(row, "block", "port.route.additionalBlocks"));
            }
        }
        fields(link, "port.route", required.toArray(String[]::new));
        return new DispatchWorkspace.RouteLink(integer(link, "block", "port.route"), string(link, "label", "port.route"),
            integer(link, "interval", "port.route"), link.has("outputLine") ? integer(link, "outputLine", "port.route") : 0,
            link.has("sharedInput") && bool(link, "sharedInput", "port.route"), additional);
    }

    private DispatchWorkspace decodeWorkspace(JsonObject object) {
        if (object.size() == 0) return DispatchWorkspace.EMPTY;
        if (!object.has("ports")) object.add("ports", new JsonArray());
        if (!object.has("devices")) object.add("devices", new JsonArray());
        if (!object.has("logic")) object.add("logic", new JsonArray());
        fields(object, "workspace", "channels", "placements", "ports", "devices", "logic");
        Map<Integer, DispatchWorkspace.Channel> channels = new HashMap<>();
        Map<UUID, DispatchWorkspace.Placement> placements = new HashMap<>();
        for (var value : array(object, "channels", DispatchWorkspace.CHANNEL_COUNT, "workspace")) {
            String path = "workspace.channels";
            var entry = object(value, path);
            var kind = entry.has("kind") ? DispatchWorkspace.ChannelKind.valueOf(string(entry, "kind", path)) : null;
            logicFields(entry, List.of("channel", "name", "enabled"), "kind", "orderedOutputs", "interval", "unit");
            if (channels.putIfAbsent(integer(entry, "channel", path), new DispatchWorkspace.Channel(
                    string(entry, "name", path), bool(entry, "enabled", path), kind,
                    entry.has("orderedOutputs") && bool(entry, "orderedOutputs", path),
                    entry.has("interval") ? integer(entry, "interval", path) : Program.DEFAULT_INTERVAL_TICKS,
                    entry.has("unit") ? longNumber(entry, "unit", path) : 1)) != null) throw invalid(path, "DUPLICATE_CHANNEL");
        }
        for (var value : array(object, "placements", 128, "workspace")) {
            String path = "workspace.placements";
            var entry = object(value, path);
            boolean sided = entry.has("endpoint");
            if (sided) fields(entry, path, "id", "channel", "endpoint", "face");
            else fields(entry, path, "id", "channel");
            var placement = new DispatchWorkspace.Placement(integer(entry, "channel", path),
                sided ? uuid(entry, "endpoint", path) : null, sided ? string(entry, "face", path) : null);
            if (placements.putIfAbsent(uuid(entry, "id", path), placement) != null) throw invalid(path, "DUPLICATE_PLACEMENT");
        }
        Map<DispatchWorkspace.Placement, DispatchWorkspace.Port> ports = new HashMap<>();
        for (var value : array(object, "ports", 128, "workspace")) {
            String path = "workspace.ports";
            var entry = object(value, path);
            var keys = new ArrayList<>(List.of("channel","endpoint","face","mode","amount","retain","priority"));
            if (entry.has("mark")) keys.add("mark");
            if (entry.has("unit")) keys.add("unit");
            if (entry.has("card")) keys.add("card");
            if (entry.has("signalLevel")) keys.add("signalLevel");
            if (entry.has("filters")) keys.add("filters");
            if (entry.has("mainInsertLimit")) keys.add("mainInsertLimit");
            if (entry.has("tagOutput")) keys.add("tagOutput");
            if (entry.has("redstoneDispatch")) keys.add("redstoneDispatch");
            if (entry.has("route")) keys.add("route");
            if (entry.has("redstoneChannel")) keys.add("redstoneChannel");
            if (entry.has("internalSignal")) keys.add("internalSignal");
            if (entry.has("redstoneSource")) keys.add("redstoneSource");
            fields(entry, path, keys.toArray(String[]::new));
            var cell = new DispatchWorkspace.Placement(integer(entry,"channel",path),uuid(entry,"endpoint",path),string(entry,"face",path));
            // Legacy internal-only outputs must never become physical outputs on migration.
            if (entry.has("internalSignal") && bool(entry, "internalSignal", path)) continue;
            if (ports.putIfAbsent(cell, decodePort(entry)) != null) throw invalid(path, "DUPLICATE_PORT");
        }
        Map<UUID, DispatchWorkspace.DeviceDirections> devices = new HashMap<>();
        for (var value : array(object, "devices", 256, "workspace")) {
            String path = "workspace.devices";
            var entry = object(value, path);
            fields(entry,path,"endpoint","defaultFace","addedFaces");
            Set<String> faces = new HashSet<>();
            for (var face : array(entry,"addedFaces",DispatchWorkspace.FACES.size() - 1,path)) {
                if (!face.isJsonPrimitive() || !face.getAsJsonPrimitive().isString() || !faces.add(face.getAsString()))
                    throw invalid(path,"WORKSPACE_FACE");
            }
            var directions = new DispatchWorkspace.DeviceDirections(string(entry,"defaultFace",path),faces);
            if (devices.putIfAbsent(uuid(entry,"endpoint",path),directions) != null) throw invalid(path,"DUPLICATE_DEVICE");
        }
        Map<DispatchWorkspace.Placement, LogicChannel.Setting> logic = new HashMap<>();
        for (var value : array(object, "logic", 64, "workspace")) {
            var entry = object(value, "logic");
            fields(entry, "logic", "channel", "endpoint", "face", "setting");
            if (logic.putIfAbsent(decodeCell(entry), decodeLogic(object(entry.get("setting"), "logic"))) != null)
                throw invalid("workspace.logic", "DUPLICATE_LOGIC");
        }
        return new DispatchWorkspace(channels, placements, ports, devices, logic);
    }

    private static Decoded failed(byte[] bytes, String path, String code) { return new Decoded(new EvalResult.Error<>(path, code), bytes); }
    private static String unicode(String text) {
        for(int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            if(Character.isHighSurrogate(c)) {
                if(i+1>=text.length() || !Character.isLowSurrogate(text.charAt(i+1)))throw invalid("program","INVALID_UNICODE");
                i++;
            } else if(Character.isLowSurrogate(c))throw invalid("program","INVALID_UNICODE");
        }
        return text;
    }
    private static String bounded(String text, String path) {
        if (text == null || text.length() > MAX_STRING) throw invalid(path, "STRING_LIMIT"); return unicode(text);
    }
    /** Lexical first pass bounds decoded string lengths and nesting before Gson allocates strings/trees. */
    private static void scan(String text) {
        int depth = 0, length = 0, token = 0; boolean inString = false, escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    if (c == 'u') {
                        if (i + 4 >= text.length()) throw invalid("program", "MALFORMED_JSON");
                        for (int n = 1; n <= 4; n++) if (Character.digit(text.charAt(i + n), 16) < 0) throw invalid("program", "MALFORMED_JSON");
                        i += 4;
                    } else if ("\"\\/bfnrt".indexOf(c) < 0) throw invalid("program", "MALFORMED_JSON");
                    escaped = false; length++;
                } else if (c == '\\') escaped = true;
                else if (c == '"') { inString = false; continue; }
                else { if (c < 32) throw invalid("program", "MALFORMED_JSON"); length++; }
                if (length > MAX_STRING) throw invalid("program", "STRING_LIMIT");
            } else if (c == '"') { inString = true; length = 0; token = 0; }
            else if (c == '{' || c == '[') { if (++depth > MAX_JSON_DEPTH) throw invalid("program", "DEPTH_LIMIT"); token = 0; }
            else if (c == '}' || c == ']') { if (--depth < 0) throw invalid("program", "MALFORMED_JSON"); token = 0; }
            else if (c == ',' || c == ':' || Character.isWhitespace(c)) token = 0;
            else if (++token > 128) throw invalid("program", "TOKEN_LIMIT");
        }
        if (inString || escaped || depth != 0) throw invalid("program", "MALFORMED_JSON");
    }
    private static JsonElement read(JsonReader reader, int depth, int[] count) throws IOException {
        if (depth > MAX_JSON_DEPTH) throw invalid("program", "DEPTH_LIMIT");
        if (++count[0] > 16384) throw invalid("program", "NODE_LIMIT");
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                reader.beginObject(); JsonObject result = new JsonObject(); int fields = 0;
                while (reader.hasNext()) {
                    if (++fields > 256) throw invalid(reader.getPath(), "FIELD_LIMIT");
                    String name = unicode(reader.nextName()); if (result.has(name)) throw invalid(reader.getPath(), "DUPLICATE_FIELD");
                    result.add(name, read(reader, depth + 1, count));
                }
                reader.endObject(); yield result;
            }
            case BEGIN_ARRAY -> {
                String path = reader.getPath();
                int max = path.equals("$.variables") || path.equals("$.rules") ? 64
                    : !path.contains(".value") && path.endsWith(".actions") ? 16
                    : !path.contains(".value") && path.endsWith(".arguments") ? 2 : 256;
                reader.beginArray(); JsonArray result = new JsonArray(); int size = 0;
                while (reader.hasNext()) {
                    if (++size > max) throw invalid(reader.getPath(), "LIST_LIMIT");
                    result.add(read(reader, depth + 1, count));
                }
                reader.endArray(); yield result;
            }
            case STRING -> new JsonPrimitive(unicode(reader.nextString()));
            case NUMBER -> new JsonPrimitive(new java.math.BigDecimal(reader.nextString()));
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL -> { reader.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw invalid(reader.getPath(), "MALFORMED_JSON");
        };
    }
    private static JsonObject object(JsonElement element, String path) {
        if (element == null || !element.isJsonObject()) throw invalid(path, "EXPECTED_OBJECT"); return element.getAsJsonObject();
    }
    private static JsonElement required(JsonObject o, String key, String path) {
        if (!o.has(key) || o.get(key).isJsonNull()) throw invalid(path + "." + key, "MISSING_FIELD"); return o.get(key);
    }
    private static void fields(JsonObject o, String path, String... names) {
        Set<String> allowed = Set.of(names);
        for (String key : o.keySet()) if (!allowed.contains(key)) throw invalid(path + "." + key, "UNKNOWN_FIELD");
        for (String name : names) required(o, name, path);
    }
    private static JsonArray array(JsonObject o, String key, int max, String path) {
        var e = required(o, key, path); if (!e.isJsonArray()) throw invalid(path, "EXPECTED_LIST");
        var a = e.getAsJsonArray(); if (a.size() > max) throw invalid(path, "LIST_LIMIT"); return a;
    }
    private static String string(JsonObject o, String key, String path) {
        var e = required(o, key, path);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw invalid(path + "." + key, "EXPECTED_STRING");
        return bounded(e.getAsString(), path + "." + key);
    }
    private static long longNumber(JsonObject o, String key, String path) {
        var e = required(o, key, path);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw invalid(path + "." + key, "EXPECTED_INT64");
        try { return e.getAsBigDecimal().longValueExact(); }
        catch (ArithmeticException e1) { throw invalid(path + "." + key, "INVALID_INT64"); }
    }
    private static int integer(JsonObject o, String key, String path) {
        long n = longNumber(o, key, path); if (n < Integer.MIN_VALUE || n > Integer.MAX_VALUE) throw invalid(path + "." + key, "INVALID_INT32"); return (int) n;
    }
    private static boolean bool(JsonObject o, String key, String path) {
        var e = required(o, key, path);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) throw invalid(path + "." + key, "EXPECTED_BOOL"); return e.getAsBoolean();
    }
    private static UUID uuid(JsonObject o, String key, String path) {
        String s = string(o, key, path); try {
            UUID id = UUID.fromString(s); if (!id.toString().equals(s)) throw new IllegalArgumentException(); return id;
        } catch (IllegalArgumentException bad) { throw invalid(path + "." + key, "INVALID_UUID"); }
    }
    private static ValueType type(JsonObject o, String key, String path) {
        try {
            ValueType t = ValueType.valueOf(string(o, key, path));
            return t;
        } catch (IllegalArgumentException bad) { throw invalid(path + "." + key, "UNSUPPORTED_RESOURCE"); }
    }
    private JsonObject encodeExpression(Program.Expression expression, int depth, int[] count) {
        if (depth > 32) throw invalid("expression", "DEPTH_LIMIT");
        if (++count[0] > LogicValidator.MAX_NODES) throw invalid("expression", "NODE_LIMIT");
        JsonObject o = new JsonObject(); o.addProperty("id", expression.id().toString());
        if (expression instanceof Program.Literal l) {
            o.addProperty("kind", "literal"); o.addProperty("type", l.type().name());
            if (!LogicValues.valid(l.type(), l.value())) throw invalid("literal.value", "INVALID_LITERAL");
            JsonElement value = switch (l.type()) {
                case BOOL -> new JsonPrimitive((Boolean) l.value());
                case DECIMAL -> new JsonPrimitive((Double) l.value());
                case INT64, ITEM_AMOUNT, FLUID_AMOUNT_MB, FE_AMOUNT, CHEMICAL_AMOUNT, SOURCE_AMOUNT, MANA_AMOUNT, REDSTONE_LEVEL -> new JsonPrimitive((Long) l.value());
                case STRING -> new JsonPrimitive((String) l.value());
                case ENDPOINT_REF -> encodeEndpoint((EndpointRef) l.value());
                case ITEM_KEY, FLUID_KEY, CHEMICAL_KEY -> { if (keys == null) throw invalid("literal.value", "REGISTRIES_REQUIRED"); yield keys.encode(l.type(), l.value()); }
                default -> throw invalid("literal.type", "UNSUPPORTED_CHEMICAL");
            };
            o.add("value", value);
        } else if (expression instanceof Program.Reference r) {
            o.addProperty("kind", "reference"); o.addProperty("variableId", r.variableId().toString());
        } else if (expression instanceof Program.Read r) {
            o.addProperty("kind", "read"); o.addProperty("type", r.type().name()); o.addProperty("selector", bounded(r.selector(), "read.selector")); o.add("endpoint", encodeEndpoint(r.endpoint()));encodeMark(o,r.mark());
        } else if (expression instanceof Program.Operation op) {
            o.addProperty("kind", "operation"); o.addProperty("operator", op.operator().name());
            int expected = op.operator() == Program.Operator.NOT ? 1 : 2;
            if (op.arguments().size() != expected) throw invalid("expression.arguments", "ARITY");
            JsonArray args = new JsonArray(); for (var e : op.arguments()) args.add(encodeExpression(e, depth + 1, count)); o.add("arguments", args);
        }
        return o;
    }
    private Program.Expression expression(JsonElement element, String path, int depth, int[] count) {
        if (depth > 32) throw invalid(path, "DEPTH_LIMIT");
        if (++count[0] > LogicValidator.MAX_NODES) throw invalid(path, "NODE_LIMIT");
        var o = object(element, path); UUID id = uuid(o, "id", path);
        return switch (string(o, "kind", path)) {
            case "literal" -> {
                fields(o, path, "kind", "id", "type", "value"); ValueType t = type(o, "type", path); Object value;
                value = switch (t) {
                    case BOOL -> bool(o, "value", path);
                    case INT64, ITEM_AMOUNT, FLUID_AMOUNT_MB, FE_AMOUNT, CHEMICAL_AMOUNT, SOURCE_AMOUNT, MANA_AMOUNT, REDSTONE_LEVEL -> longNumber(o, "value", path);
                    case DECIMAL -> {
                        var e = required(o, "value", path);
                        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw invalid(path + ".value", "INVALID_LITERAL");
                        yield e.getAsDouble();
                    }
                    case STRING -> string(o, "value", path);
                    case ENDPOINT_REF -> endpoint(required(o, "value", path), path + ".value");
                    case ITEM_KEY, FLUID_KEY, CHEMICAL_KEY -> {
                        if (keys == null) throw invalid(path + ".value", "REGISTRIES_REQUIRED");
                        try { yield keys.decode(t, required(o, "value", path)); }
                        catch (RuntimeException bad) { throw invalid(path + ".value", "INVALID_KEY"); }
                    }
                    default -> throw invalid(path + ".type", "UNSUPPORTED_CHEMICAL");
                };
                if (!LogicValues.valid(t, value)) throw invalid(path + ".value", "INVALID_LITERAL");
                yield new Program.Literal(id, t, value);
            }
            case "reference" -> { fields(o, path, "kind", "id", "variableId"); yield new Program.Reference(id, uuid(o, "variableId", path)); }
            case "read" -> {
                if(o.has("mark"))fields(o,path,"kind","id","endpoint","type","selector","mark");
                else fields(o, path, "kind", "id", "endpoint", "type", "selector");
                yield new Program.Read(id, endpoint(required(o, "endpoint", path), path + ".endpoint"), type(o, "type", path), string(o, "selector", path),decodeMark(o,path));
            }
            case "operation" -> {
                fields(o, path, "kind", "id", "operator", "arguments"); Program.Operator operator;
                try { operator = Program.Operator.valueOf(string(o, "operator", path)); }
                catch (IllegalArgumentException bad) { throw invalid(path + ".operator", "UNKNOWN_OPERATOR"); }
                JsonArray args = array(o, "arguments", 2, path + ".arguments");
                if (args.size() != (operator == Program.Operator.NOT ? 1 : 2)) throw invalid(path + ".arguments", "ARITY");
                List<Program.Expression> es = new ArrayList<>(args.size());
                for (int i = 0; i < args.size(); i++) es.add(expression(args.get(i), path + ".arguments[" + i + "]", depth + 1, count));
                yield new Program.Operation(id, operator, es);
            }
            default -> throw invalid(path + ".kind", "UNKNOWN_EXPRESSION");
        };
    }
    private static JsonObject encodeEndpoint(EndpointRef ref) {
        JsonObject o = new JsonObject();
        if (ref instanceof EndpointRef.Interface i) {
            o.addProperty("kind", "interface");
            o.addProperty("id", i.endpointId().toString());
            if (i.face() != null) o.addProperty("face", i.face().name());
        }
        else if (ref instanceof EndpointRef.Me m) { o.addProperty("kind", "me"); o.addProperty("id", m.dispatcherId().toString()); }
        else throw invalid("endpoint", "INVALID_ENDPOINT");
        return o;
    }
    private static EndpointRef endpoint(JsonElement e, String path) {
        var o = object(e, path); UUID id = uuid(o, "id", path);
        return switch (string(o, "kind", path)) {
            case "interface" -> {
                if (o.has("face")) fields(o, path, "kind", "id", "face");
                else fields(o, path, "kind", "id");
                yield new EndpointRef.Interface(id, optionalFace(o, path));
            }
            case "me" -> {
                fields(o, path, "kind", "id");
                yield new EndpointRef.Me(id);
            }
            default -> throw invalid(path, "INVALID_ENDPOINT");
        };
    }
    private static EndpointRef.Face optionalFace(JsonObject o, String path) {
        if (!o.has("face")) return null;
        try { return EndpointRef.Face.valueOf(string(o, "face", path)); }
        catch (IllegalArgumentException ex) { throw invalid(path + ".face", "INVALID_MACHINE_FACE"); }
    }
    private JsonObject encodeFilter(ResourceFilter filter) {
        var json = new JsonObject();
        var groups = new JsonArray();
        for (var group : filter.groups()) {
            var row = new JsonObject();
            encodeMark(row, group.mark());
            if (!group.selector().isEmpty()) row.addProperty("selector", group.selector());
            if (!group.excludedTag().isEmpty()) row.addProperty("exclude", group.excludedTag());
            if (group.maximum() != null) row.addProperty("maximum", group.maximum());
            groups.add(row);
        }
        json.add("groups", groups);
        if (!filter.legacyIds().isEmpty()) {
            var ids = new JsonArray();
            filter.legacyIds().forEach(ids::add);
            json.add("legacyIds", ids);
        }
        return json;
    }

    private ResourceFilter decodeFilter(JsonObject json) {
        if (json.has("groups")) {
            logicFields(json, List.of("groups"), "legacyIds");
            var groups = new ArrayList<ResourceFilter.Group>();
            for (var value : array(json, "groups", ResourceFilter.MAX_GROUPS, "filters")) {
                var row = object(value, "filters.groups");
                logicFields(row, List.of(), "mark", "selector", "exclude", "maximum");
                groups.add(new ResourceFilter.Group(decodeMark(row, "filters.groups"),
                    row.has("selector") ? string(row, "selector", "filters.groups") : "",
                    row.has("exclude") ? string(row, "exclude", "filters.groups") : "",
                    row.has("maximum") ? longNumber(row, "maximum", "filters.groups") : null));
            }
            var ids = new ArrayList<String>();
            if (json.has("legacyIds")) for (var id : array(json, "legacyIds", 3, "filters")) {
                if (!id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()) throw invalid("filters", "RESOURCE_FILTER");
                ids.add(id.getAsString());
            }
            return new ResourceFilter(groups, ids);
        }
        if (json.has("ids")) fields(json, "filters", "marks", "tags", "ids");
        else fields(json, "filters", "marks", "tags");
        var marks = new ArrayList<ResourceMark>();
        var tags = new ArrayList<String>();
        for (var mark : array(json, "marks", 3, "filters")) {
            var entry = object(mark, "filters");
            fields(entry, "filters", "mark");
            marks.add(decodeMark(entry, "filters"));
        }
        for (var tag : array(json, "tags", 3, "filters")) {
            if (!tag.isJsonPrimitive() || !tag.getAsJsonPrimitive().isString()) throw invalid("filters", "RESOURCE_FILTER");
            tags.add(tag.getAsString());
        }
        var ids = new ArrayList<String>();
        if (json.has("ids")) for (var id : array(json, "ids", 3, "filters")) {
            if (!id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()) throw invalid("filters", "RESOURCE_FILTER");
            ids.add(id.getAsString());
        }
        return new ResourceFilter(marks, tags, ids);
    }

    private void encodeMark(JsonObject object,ResourceMark mark){
        if(mark==null)return;if(keys==null)throw invalid("mark","REGISTRIES_REQUIRED");
        var encoded=new JsonObject();encoded.addProperty("type",mark.type().name());encoded.add("key",keys.encode(mark.type(),mark.key()));object.add("mark",encoded);
    }
    private ResourceMark decodeMark(JsonObject object,String path){
        if(!object.has("mark"))return null;if(keys==null)throw invalid(path+".mark","REGISTRIES_REQUIRED");
        var mark=object(object.get("mark"),path+".mark");fields(mark,path+".mark","type","key");var kind=type(mark,"type",path+".mark");
        try{return new ResourceMark(kind,keys.decode(kind,required(mark,"key",path+".mark")));}
        catch(RuntimeException invalid){throw invalid(path+".mark","INVALID_RESOURCE_MARK");}
    }
    private JsonObject encodeAction(Program.Action action, int[] count) {
        JsonObject o = new JsonObject(); o.addProperty("id", action.id().toString());
        if (action instanceof Program.SetRedstone r) {
            o.addProperty("kind", "redstone"); o.addProperty("interfaceId", r.interfaceId().toString()); o.add("level", encodeExpression(r.level(), 1, count));
            if(r.pulseTicks()!=0)o.addProperty("pulseTicks",r.pulseTicks());
            if(r.face()!=null)o.addProperty("face",r.face().name());
        } else if (action instanceof Program.Transfer t) {
            if (t.sources().size() > 256 || t.targets().size() > 256) throw invalid("action.endpoints", "ENDPOINT_LIMIT");
            o.addProperty("kind", "transfer"); o.addProperty("amountType", t.amountType().name()); o.addProperty("selector", bounded(t.selector(), "action.selector"));encodeMark(o,t.mark());
            o.add("amountPerRun", encodeExpression(t.amountPerRun(), 1, count)); o.add("retainAtSource", encodeExpression(t.retainAtSource(), 1, count));
            o.addProperty("firstSlot", t.firstSlot()); o.addProperty("lastSlot", t.lastSlot()); o.addProperty("priority", t.priority());
            JsonArray sources = new JsonArray(), targets = new JsonArray(); for (var r : t.sources()) sources.add(encodeEndpoint(r)); for (var r : t.targets()) targets.add(encodeEndpoint(r));
            o.add("sources", sources); o.add("targets", targets);
            if (!t.sourceFilter().empty()) o.add("sourceFilter", encodeFilter(t.sourceFilter()));
            if (!t.targetFilter().empty()) o.add("targetFilter", encodeFilter(t.targetFilter()));
            if (t.fillTargets()) o.addProperty("fillTargets", true);
        }
        return o;
    }
    private Program.Action action(JsonElement e, String path, int[] count) {
        var o = object(e, path); UUID id = uuid(o, "id", path);
        return switch (string(o, "kind", path)) {
            case "redstone" -> {
                var fields=new ArrayList<>(List.of("kind","id","interfaceId","level"));
                if(o.has("pulseTicks"))fields.add("pulseTicks");
                if(o.has("face"))fields.add("face");
                fields(o,path,fields.toArray(String[]::new));
                yield new Program.SetRedstone(id, uuid(o, "interfaceId", path), expression(required(o, "level", path), path + ".level", 1, count),o.has("pulseTicks")?integer(o,"pulseTicks",path):0,optionalFace(o,path));
            }
            case "transfer" -> {
                var fields = new ArrayList<>(List.of("kind", "id", "amountType", "selector", "amountPerRun", "retainAtSource",
                    "sources", "targets", "firstSlot", "lastSlot", "priority"));
                for (String optional : List.of("mark", "sourceFilter", "targetFilter", "fillTargets")) if (o.has(optional)) fields.add(optional);
                fields(o, path, fields.toArray(String[]::new));
                List<EndpointRef> sources = endpoints(o, "sources", path), targets = endpoints(o, "targets", path);
                yield new Program.Transfer(id, type(o, "amountType", path), string(o, "selector", path),
                    expression(required(o, "amountPerRun", path), path + ".amountPerRun", 1, count),
                    expression(required(o, "retainAtSource", path), path + ".retainAtSource", 1, count), sources, targets,
                    integer(o, "firstSlot", path), integer(o, "lastSlot", path), integer(o, "priority", path),decodeMark(o,path),
                    o.has("sourceFilter") ? decodeFilter(o.getAsJsonObject("sourceFilter")) : ResourceFilter.EMPTY,
                    o.has("targetFilter") ? decodeFilter(o.getAsJsonObject("targetFilter")) : ResourceFilter.EMPTY,
                    o.has("fillTargets") && bool(o, "fillTargets", path));
            }
            default -> throw invalid(path + ".kind", "UNKNOWN_ACTION");
        };
    }
    private static List<EndpointRef> endpoints(JsonObject o, String key, String path) {
        var a = array(o, key, 256, path + "." + key); List<EndpointRef> result = new ArrayList<>(a.size());
        for (int i = 0; i < a.size(); i++) result.add(endpoint(a.get(i), path + "." + key + "[" + i + "]")); return result;
    }
}
