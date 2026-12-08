package cn.blockforge.zhizi.compat.sfm;

import cn.blockforge.zhizi.logic.DispatchWorkspace;
import cn.blockforge.zhizi.logic.Program;
import cn.blockforge.zhizi.logic.ValueType;
import cn.blockforge.zhizi.item.DispatchCardItem;
import cn.blockforge.zhizi.logic.ResourceFilter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import net.minecraft.resources.ResourceLocation;

/** Translates a timer block with one bounded input, ordered output, and an optional stock check. */
public final class SfmChannels {
    public static final String STOCK_SELECTOR = "zhizi:sfm_stock/";
    private static final Pattern TIMER = Pattern.compile("EVERY (?:([1-9][0-9]{0,3}) )?(TICKS?|SECONDS?) DO", Pattern.CASE_INSENSITIVE);
    private static final String LABEL = "(\"[^\"]{1,64}\"|[a-zA-Z0-9_]{1,64})";
    private static final String SIDE = "(?: (TOP|BOTTOM|FRONT|BACK|LEFT|RIGHT|NORTH|EAST|SOUTH|WEST|NULL|EACH) SIDE)?";
    private static final Pattern INPUT = Pattern.compile("INPUT ([1-9][0-9]{0,17})(?: RETAIN ([0-9]{1,18}))? (.+?) FROM (EACH )?" + LABEL + SIDE, Pattern.CASE_INSENSITIVE);
    private static final Pattern CONDITION = Pattern.compile("IF " + LABEL + SIDE
        + " HAS (GT|GE|EQ|LT|LE|>=|<=|>|<|=) ([0-9]{1,18}) ([a-z0-9_:/.-]+) THEN", Pattern.CASE_INSENSITIVE);
    private static final Pattern DESTINATION = Pattern.compile(LABEL + SIDE, Pattern.CASE_INSENSITIVE);
    private static final Pattern OUTPUT_LIST = Pattern.compile("OUTPUT(?: (.+?))? TO (.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern OUTSIDE_QUOTES = Pattern.compile("\\s+(?=(?:[^\\x22]*\\x22[^\\x22]*\\x22)*[^\\x22]*$)");
    private static final String DESTINATION_SEPARATOR = ",(?=(?:[^\\x22]*\\x22[^\\x22]*\\x22)*[^\\x22]*$)";

    public static final class TranslationError extends IllegalArgumentException {
        public final int line;
        public final String reason;
        private final List<TranslationError> issues;

        public TranslationError(int line, String reason) {
            super(reason);
            this.line = line;
            this.reason = reason;
            this.issues = List.of(this);
        }

        private TranslationError(List<TranslationError> issues) {
            super(issues.getFirst().reason);
            this.line = issues.getFirst().line;
            this.reason = issues.getFirst().reason;
            this.issues = List.copyOf(issues);
        }

        public int line() { return line; }
        public List<TranslationError> issues() { return issues; }

        public static void throwIfAny(List<TranslationError> errors) {
            if (!errors.isEmpty()) throw new TranslationError(errors.stream()
                .sorted(java.util.Comparator.comparingInt(TranslationError::line)).toList());
        }
    }

    private record Line(int number, String text) {}
    private record Endpoint(UUID id, String face, String label) {}
    private record Target(Endpoint endpoint, ResourceFilter filter) {}
    private record Transfer(int line, long amount, long retain, DispatchWorkspace.ChannelKind kind, ResourceFilter filter,
                            List<Endpoint> sources, List<Target> targets, int interval, Program.Expression condition,
                            String sourceLabel, boolean each) {}
    public record Import(DispatchWorkspace workspace, List<DispatchCardItem.Content> cards) {}
    private record Selection(DispatchWorkspace.ChannelKind kind, ResourceFilter filter) {}

    private SfmChannels() {}

    public static DispatchWorkspace importLines(DispatchWorkspace workspace, List<String> source,
                                                Function<String, List<UUID>> labels) {
        var result = importWithCards(workspace, source, labels);
        if (!result.cards().isEmpty()) throw new TranslationError(1, "CARD_STORAGE_REQUIRED");
        return result.workspace();
    }

    public static Import importWithCards(DispatchWorkspace workspace, List<String> source, Function<String, List<UUID>> labels) {
        return importWithCards(workspace, source, labels, null);
    }

    public static Import importWithCards(DispatchWorkspace workspace, List<String> source, Function<String, List<UUID>> labels, UUID dispatcher) {
        var lines = lines(source);
        var transfers = new ArrayList<Transfer>();
        int index = !lines.isEmpty() && lines.getFirst().text().matches("(?i)NAME \"[^\"]*\"") ? 1 : 0;
        var errors = new ArrayList<TranslationError>();
        while (index < lines.size()) {
            int end = index + 1;
            while (end < lines.size() && !startsWith(lines.get(end), "EVERY")) end++;
            var transfer = readTransfer(lines.subList(index, end), workspace, labels, dispatcher, errors);
            if (transfer != null) transfers.add(transfer);
            index = end;
        }
        TranslationError.throwIfAny(errors);
        if (transfers.isEmpty()) throw new TranslationError(1, "EMPTY");
        var result = workspace;
        var cards = new ArrayList<DispatchCardItem.Content>();
        int channel = 1;
        for (var move : transfers) {
            while (channel <= DispatchWorkspace.CHANNEL_COUNT && result.configured(channel)) channel++;
            if (channel > DispatchWorkspace.CHANNEL_COUNT) throw new TranslationError(move.line(), "NO_EMPTY_CHANNEL");
            UUID card = null;
            if (move.condition() != null || move.interval() != Program.DEFAULT_INTERVAL_TICKS) {
                card = UUID.randomUUID();
                var expression = move.condition() == null ? new Program.Literal(UUID.randomUUID(), ValueType.BOOL, true) : move.condition();
                cards.add(new DispatchCardItem.Content(card, null,
                    new Program.Rule(card, "SFM " + move.line(), true, 0, move.interval(), expression, List.of())));
            }
            try {
                result = result.setChannel(channel, new DispatchWorkspace.Channel("", true, move.kind(), move.targets().size() > 1, move.interval()));
                boolean shared = move.sources().size() > 1;
                for (var from : move.sources()) {
                    var port = new DispatchWorkspace.Port(DispatchWorkspace.IoMode.EXTRACT, null, move.amount(), move.retain(),
                        0, 1, card, null, move.filter(), false, null, null,
                        move.kind() == DispatchWorkspace.ChannelKind.ENERGY ? null : !move.filter().empty());
                    result = result.setPort(new DispatchWorkspace.Placement(channel, from.id(), from.face()),
                        shared ? port.withRoute(new DispatchWorkspace.RouteLink(move.line(), move.sourceLabel(), move.interval(), 0, !move.each())) : port);
                }
                int priority = move.targets().size();
                for (var destination : move.targets()) {
                    var target = destination.endpoint();
                    var port = new DispatchWorkspace.Port(DispatchWorkspace.IoMode.INSERT, null, 1, 0, --priority, 1, null, null, destination.filter());
                    result = result.setPort(new DispatchWorkspace.Placement(channel, target.id(), target.face()),
                        shared ? port.withRoute(new DispatchWorkspace.RouteLink(move.line(), target.label(), move.interval())) : port);
                }
            } catch (IllegalArgumentException unsupported) {
                throw new TranslationError(move.line(), unsupported.getMessage());
            }
        }
        return new Import(result, List.copyOf(cards));
    }

    private static Transfer readTransfer(List<Line> block, DispatchWorkspace workspace,
                                         Function<String, List<UUID>> labels, UUID dispatcher, List<TranslationError> errors) {
        var header = block.getFirst();
        int interval = 0;
        var timer = TIMER.matcher(header.text());
        if (timer.matches()) {
            int count = timer.group(1) == null ? 1 : Integer.parseInt(timer.group(1));
            interval = count * (timer.group(2).toUpperCase(Locale.ROOT).startsWith("SECOND") ? 20 : 1);
        }
        int before = errors.size();
        if (interval < 1 || interval > 1200) errors.add(new TranslationError(header.number(), "TIMER"));
        Program.Expression condition = null;
        SfmRouteDraft.Type selected = null;
        List<Endpoint> sources = List.of();
        String sourceLabel = "";
        boolean each = false;
        var targets = new ArrayList<Target>();
        long amount = 0, retain = 0;
        int ends = 0;
        boolean conditional = block.size() > 1 && startsWith(block.get(1), "IF");
        boolean hasInput = false;
        boolean hasOutput = false;
        for (int i = 1; i < block.size(); i++) {
            var line = block.get(i);
            var in = INPUT.matcher(line.text());
            var out = OUTPUT_LIST.matcher(line.text());
            try {
                if (i == 1 && conditional) {
                    var predicate = CONDITION.matcher(line.text());
                    if (!predicate.matches()) throw new TranslationError(line.number(), "CONDITION");
                    condition = condition(line, predicate, labels, workspace, dispatcher);
                } else if (startsWith(line, "INPUT")) {
                    if (hasInput || ends > 0) throw new TranslationError(line.number(), "INPUT");
                    hasInput = true;
                    if (!in.matches()) throw new TranslationError(line.number(), "INPUT");
                    selected = SfmRouteDraft.resources(in.group(3), line.number(), true);
                    each = in.group(4) != null;
                    sourceLabel = unquote(in.group(5));
                    sources = endpoints(in.group(5), in.group(6), line.number(), labels, workspace, dispatcher);
                    amount = Long.parseLong(in.group(1));
                    retain = in.group(2) == null ? 0 : Long.parseLong(in.group(2));
                    if (selected.kind() == DispatchWorkspace.ChannelKind.ENERGY
                        && sources.stream().anyMatch(from -> DispatchWorkspace.MAIN_NETWORK.equals(from.face())))
                        throw new TranslationError(line.number(), "UNSUPPORTED_ME_RESOURCE");
                } else if (startsWith(line, "OUTPUT")) {
                    hasOutput = true;
                    if (!hasInput || ends > 0 || !out.matches()) throw new TranslationError(line.number(), "OUTPUT");
                    var output = out.group(1) == null ? null : SfmRouteDraft.resources(out.group(1), line.number(), false);
                    if (selected != null && (output == null ? selected.kind() != DispatchWorkspace.ChannelKind.ITEM
                        : output.kind() != selected.kind()))
                        errors.add(new TranslationError(line.number(), "OUTPUT_RESOURCE"));
                    var filter = output == null ? selected == null ? ResourceFilter.EMPTY : selected.filter() : output.filter();
                    for (var destination : out.group(2).split(DESTINATION_SEPARATOR)) {
                        try {
                            var parsed = DESTINATION.matcher(destination.strip());
                            if (!parsed.matches()) throw new TranslationError(line.number(), "OUTPUT");
                            for (var to : endpoints(parsed.group(1), parsed.group(2), line.number(), labels, workspace, dispatcher)) {
                                if (sources.stream().anyMatch(from -> from.id().equals(to.id()))
                                    || targets.stream().map(Target::endpoint)
                                        .anyMatch(target -> target.id().equals(to.id()) && target.face().equals(to.face())))
                                    throw new TranslationError(line.number(), "SAME_ENDPOINT");
                                if (selected != null && selected.kind() == DispatchWorkspace.ChannelKind.ENERGY
                                    && DispatchWorkspace.MAIN_NETWORK.equals(to.face()))
                                    throw new TranslationError(line.number(), "UNSUPPORTED_ME_RESOURCE");
                                targets.add(new Target(to, filter));
                            }
                        } catch (TranslationError invalid) {
                            errors.add(invalid);
                        }
                    }
                } else if (line.text().equalsIgnoreCase("END") && ends < (conditional ? 2 : 1)) {
                    if (errors.size() == before && (!hasInput || !hasOutput)) throw new TranslationError(line.number(), "OUTPUT");
                    ends++;
                } else {
                    throw new TranslationError(line.number(), conditional && startsWith(line, "ELSE")
                        ? "CONDITIONAL_BRANCH" : "UNSUPPORTED_STATEMENT");
                }
            } catch (TranslationError invalid) {
                errors.add(invalid);
            }
        }
        if (ends < (conditional ? 2 : 1) && errors.size() == before)
            errors.add(new TranslationError(header.number(), "TRUNCATED"));
        if (targets.size() > 16) errors.add(new TranslationError(header.number(), "OUTPUT_LIMIT"));
        if (errors.size() != before) return null;
        return new Transfer(header.number(), amount, retain, selected.kind(), selected.filter(),
            sources, List.copyOf(targets), interval, condition, sourceLabel, each);
    }

    private static boolean startsWith(Line line, String keyword) {
        return line.text().equalsIgnoreCase(keyword) || line.text().regionMatches(true, 0, keyword + " ", 0, keyword.length() + 1);
    }

    private static List<Line> lines(List<String> source) {
        if (source.size() > 100) throw new TranslationError(101, "TOO_LONG");
        var lines = new ArrayList<Line>();
        for (int i = 0; i < source.size(); i++) {
            var line = OUTSIDE_QUOTES.matcher(SfmRouteDraft.uncommented(source.get(i)).strip()).replaceAll(" ");
            if (!line.isBlank() && !line.startsWith("--")) lines.add(new Line(i + 1, line));
        }
        return lines;
    }

    public static List<String> labelsIn(List<String> source) {
        var labels = new java.util.LinkedHashSet<String>();
        for (var line : lines(source)) {
            var input = INPUT.matcher(line.text());
            var output = OUTPUT_LIST.matcher(line.text());
            var condition = CONDITION.matcher(line.text());
            if (input.matches()) labels.add(unquote(input.group(5)));
            if (condition.matches()) labels.add(unquote(condition.group(1)));
            if (output.matches()) {
                for (String destination : output.group(2).split(DESTINATION_SEPARATOR)) {
                    var parsed = DESTINATION.matcher(destination.strip());
                    if (parsed.matches()) labels.add(unquote(parsed.group(1)));
                }
            }
        }
        return List.copyOf(labels);
    }

    private static String unquote(String label) {
        return label.startsWith("\"") ? label.substring(1, label.length() - 1) : label;
    }

    private static String resource(String value, int line) {
        var resource = ResourceLocation.tryParse(value.toLowerCase(Locale.ROOT));
        if (resource == null || !value.contains(":") || value.length() > 128) throw new TranslationError(line, "RESOURCE");
        return resource.toString();
    }

    private static Selection selection(String text, int line) {
        var id = text.toLowerCase(Locale.ROOT);
        if (isEnergy(id)) return new Selection(DispatchWorkspace.ChannelKind.ENERGY, ResourceFilter.EMPTY);
        if (id.startsWith("sfm:") && id.chars().filter(c -> c == ':').count() == 3) id = id.substring(4);
        var kind = DispatchWorkspace.ChannelKind.ITEM;
        if (id.chars().filter(c -> c == ':').count() == 2) {
            if (id.startsWith("item:")) id = id.substring(5);
            else if (id.startsWith("fluid:")) {
                kind = DispatchWorkspace.ChannelKind.FLUID;
                id = id.substring(6);
            }
        }
        return new Selection(kind, new ResourceFilter(List.of(), List.of(), List.of(resource(id, line))));
    }

    private static Program.Expression condition(Line line, java.util.regex.Matcher match,
                                                Function<String, List<UUID>> labels, DispatchWorkspace workspace, UUID dispatcher) {
        var ref = endpoint(match.group(1), match.group(2), line.number(), labels, workspace, dispatcher);
        var resource = selection(match.group(5), line.number());
        var type = resource.kind().type();
        if (DispatchWorkspace.MAIN_NETWORK.equals(ref.face()) && type == ValueType.FE_AMOUNT)
            throw new TranslationError(line.number(), "UNSUPPORTED_ME_RESOURCE");
        var op = switch (match.group(3).toUpperCase(Locale.ROOT)) {
            case "GT", ">" -> Program.Operator.GT;
            case "GE", ">=" -> Program.Operator.GE;
            case "LT", "<" -> Program.Operator.LT;
            case "LE", "<=" -> Program.Operator.LE;
            default -> Program.Operator.EQ;
        };
        var endpoint = workspace.endpoint(new DispatchWorkspace.Placement(1, ref.id(), ref.face()));
        return new Program.Operation(UUID.randomUUID(), op, List.of(
            new Program.Read(UUID.randomUUID(), endpoint, type,
                STOCK_SELECTOR + (resource.filter().ids().isEmpty() ? "fe" : resource.filter().ids().getFirst())),
            new Program.Literal(UUID.randomUUID(), type, Long.parseLong(match.group(4)))));
    }

    private static boolean isEnergy(String value) {
        return value.equals("fe::") || value.equals("fe:") || value.equals("forge_energy::") || value.equals("sfm:forge_energy::");
    }

    private static Endpoint endpoint(String label, String side, int line, Function<String, List<UUID>> labels, DispatchWorkspace ws, UUID dispatcher) {
        var matches = endpoints(label, side, line, labels, ws, dispatcher);
        if (matches.size() != 1) throw new TranslationError(line, "AMBIGUOUS_LABEL");
        return matches.getFirst();
    }

    private static List<Endpoint> endpoints(String label, String side, int line, Function<String, List<UUID>> labels,
            DispatchWorkspace ws, UUID dispatcher) {
        var name = unquote(label);
        var matches = labels.apply(name);
        if (matches == null || matches.isEmpty()) throw new TranslationError(line, "UNKNOWN_LABEL");
        var result = new ArrayList<Endpoint>();
        for (var id : matches) result.add(new Endpoint(id, endpointFace(id, side, line, ws, dispatcher), name));
        return List.copyOf(result);
    }

    private static String endpointFace(UUID id, String side, int line, DispatchWorkspace ws, UUID dispatcher) {
        if (id.equals(dispatcher)) return DispatchWorkspace.MAIN_NETWORK;
        String face = side == null ? DispatchWorkspace.BASE_FACE : switch (side.toUpperCase(Locale.ROOT)) {
            case "TOP" -> "up";
            case "BOTTOM" -> "down";
            case "NULL", "EACH" -> DispatchWorkspace.BASE_FACE;
            default -> throw new TranslationError(line, "UNSUPPORTED_SIDE");
        };
        if (!DispatchWorkspace.BASE_FACE.equals(face) && !ws.directions(id).addedFaces().contains(face))
            throw new TranslationError(line, "UNCONFIGURED_FACE");
        if (DispatchWorkspace.BASE_FACE.equals(face) && !ws.directions(id).defaultFace().equals(DispatchWorkspace.BASE_FACE))
            throw new TranslationError(line, "CONTACT_FACE_CONFLICT");
        return face;
    }

    public static List<String> export(DispatchWorkspace workspace, Function<UUID, String> labels) {
        return export(workspace, labels, id -> null);
    }

    public static List<String> export(DispatchWorkspace workspace, Function<UUID, String> labels,
                                      Function<UUID, DispatchCardItem.Content> cards) {
        var lines = new ArrayList<String>();
        for (int number = 1; number <= DispatchWorkspace.CHANNEL_COUNT; number++) {
            if (!workspace.configured(number)) continue;
            int channel = number;
            var kind = workspace.channel(channel).kind();
            var ports = workspace.ports().entrySet().stream().filter(entry -> entry.getKey().channel() == channel).toList();
            if (ports.stream().map(Map.Entry::getValue).anyMatch(port -> port.mainInsertLimit() != null || port.filter().limited()))
                throw new TranslationError(channel, "PORT_CALL_LIMIT");
            if (!workspace.channel(channel).enabled() || workspace.logic().keySet().stream().anyMatch(cell -> cell.channel() == channel)
                || workspace.placements().values().stream().anyMatch(cell -> cell.channel() == channel)
                ) throw new TranslationError(channel, "CHANNEL_SHAPE");
            var linked = new java.util.TreeMap<Integer, List<Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port>>>();
            for (var port : ports) if (port.getValue().route() != null)
                linked.computeIfAbsent(port.getValue().route().block(), unused -> new ArrayList<>()).add(port);
            for (var route : linked.values()) exportLinked(lines, workspace, kind, route);
            if (!linked.isEmpty()) {
                ports = ports.stream().filter(entry -> entry.getValue().route() == null).toList();
                if (ports.isEmpty()) continue;
            }
            if (ports.size() < 2 || ports.size() > 2 && !workspace.channel(channel).orderedOutputs())
                throw new TranslationError(channel, "CHANNEL_SHAPE");
            var input = ports.stream().filter(entry -> entry.getValue().mode() == DispatchWorkspace.IoMode.EXTRACT).findFirst().orElseThrow(() -> new TranslationError(channel, "INPUT"));
            var outputs = ports.stream().filter(entry -> entry.getValue().mode() == DispatchWorkspace.IoMode.INSERT)
                .sorted(java.util.Comparator.<Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port>>comparingInt(entry -> entry.getValue().priority()).reversed())
                .toList();
            if (outputs.size() + 1 != ports.size()) throw new TranslationError(channel, "OUTPUT");
            if (outputs.stream().anyMatch(output -> output.getValue().card() != null
                || !output.getValue().filter().empty() && !output.getValue().filter().equals(input.getValue().filter())
                || input.getKey().endpointId().equals(output.getKey().endpointId())))
                throw new TranslationError(channel, "CHANNEL_FILTER");
            var filter = input.getValue().filter();
            String resource = linkedFilter(kind, filter, channel).stripTrailing();
            if (resource.isEmpty()) throw new TranslationError(channel, "CHANNEL_FILTER");
            int interval = workspace.channel(channel).interval();
            String ifLine = null;
            if (input.getValue().card() != null) {
                var card = cards.apply(input.getValue().card());
                if (card == null || card.rule() == null || !card.rule().enabled() || card.rule().trigger() != Program.Trigger.LEVEL)
                    throw new TranslationError(channel, "CARD_UNSUPPORTED");
                interval = card.rule().intervalTicks();
                ifLine = exportCondition(card.rule().condition(), workspace, labels, channel);
            }
            lines.add("EVERY " + interval + " TICKS DO");
            if (ifLine != null) lines.add("    " + ifLine);
            String indent = ifLine == null ? "    " : "        ";
            lines.add(indent + "INPUT " + input.getValue().amount() + (input.getValue().retain() == 0 ? "" : " RETAIN " + input.getValue().retain())
                + " " + resource + " FROM " + exportEndpoint(input, workspace, labels, channel));
            lines.add(indent + "OUTPUT " + (kind == DispatchWorkspace.ChannelKind.ITEM ? "" : resource + " ")
                + "TO " + outputs.stream().map(output -> exportEndpoint(output, workspace, labels, channel))
                    .collect(java.util.stream.Collectors.joining(", ")));
            if (ifLine != null) lines.add("    END");
            lines.add("END");
        }
        if (lines.isEmpty()) throw new TranslationError(1, "EMPTY");
        return List.copyOf(lines);
    }

    private static void exportLinked(List<String> lines, DispatchWorkspace workspace, DispatchWorkspace.ChannelKind kind,
            List<Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port>> ports) {
        var first = ports.getFirst().getValue().route();
        int line = first.block();
        if (ports.stream().anyMatch(entry -> entry.getValue().route().outputLine() != 0))
            throw new TranslationError(line, "ORDERED_SCRIPT_EXPORT");
        var inputs = ports.stream().filter(entry -> entry.getValue().mode() == DispatchWorkspace.IoMode.EXTRACT).toList();
        var outputs = ports.stream().filter(entry -> entry.getValue().mode() == DispatchWorkspace.IoMode.INSERT)
            .sorted(java.util.Comparator.<Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port>>comparingInt(entry -> entry.getValue().priority())
                .reversed().thenComparing(entry -> entry.getValue().route().label())).toList();
        if (inputs.isEmpty() || outputs.isEmpty() || ports.stream().anyMatch(entry -> entry.getValue().card() != null))
            throw new TranslationError(line, "CHANNEL_SHAPE");
        var source = inputs.getFirst().getValue();
        if (inputs.stream().anyMatch(entry -> !entry.getValue().equals(source)))
            throw new TranslationError(line, "CHANNEL_SHAPE");
        boolean pulse = outputs.getFirst().getValue().redstoneDispatch();
        if (outputs.stream().anyMatch(entry -> entry.getValue().redstoneDispatch() != pulse))
            throw new TranslationError(line, "CHANNEL_SHAPE");
        lines.add(pulse ? "EVERY REDSTONE PULSE DO" : "EVERY " + source.route().interval() + " TICKS DO");
        String amount = source.amount() == Long.MAX_VALUE ? "" : source.amount() + " ";
        String retain = source.retain() == 0 ? "" : "RETAIN " + source.retain() + " ";
        lines.add("    INPUT " + amount + retain + linkedFilter(kind, source.filter(), line)
            + "FROM " + linkedEndpoints(workspace, inputs, line, !source.route().sharedInput()));
        var branches = new java.util.LinkedHashMap<DispatchWorkspace.Port,
            List<Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port>>>();
        for (var output : outputs) branches.computeIfAbsent(output.getValue(), unused -> new ArrayList<>()).add(output);
        for (var branch : branches.entrySet())
            lines.add("    OUTPUT " + (branch.getKey().filter().equals(source.filter()) ? ""
                : linkedFilter(kind, branch.getKey().filter(), line)) + "TO " + linkedEndpoints(workspace, branch.getValue(), line, false));
        lines.add("END");
    }

    private static String linkedFilter(DispatchWorkspace.ChannelKind kind, ResourceFilter filter, int line) {
        String type = switch (kind) {
            case ITEM -> "item";
            case FLUID -> "fluid";
            case CHEMICAL -> "gas";
            case ENERGY -> "fe";
            default -> throw new TranslationError(line, "CHANNEL_FILTER");
        };
        if (filter.empty()) return kind == DispatchWorkspace.ChannelKind.ITEM ? "" : type + ":: ";
        if (!filter.marks().isEmpty() || !filter.excludedTags().isEmpty() || filter.limited())
            throw new TranslationError(line, "CHANNEL_FILTER");
        var selectors = new ArrayList<String>();
        for (var group : filter.groups()) {
            String selector = group.selector();
            if (selector.isEmpty()) continue;
            if (selector.startsWith("#")) selectors.add((kind == DispatchWorkspace.ChannelKind.ITEM ? "" : type + ":: ") + "WITH " + selector);
            else selectors.add(type + ":" + selector);
        }
        filter.legacyIds().forEach(id -> selectors.add(type + ":" + id));
        if (selectors.isEmpty() || selectors.size() > ResourceFilter.MAX_GROUPS
            || selectors.size() > 1 && !filter.tags().isEmpty()) throw new TranslationError(line, "CHANNEL_FILTER");
        return String.join(" OR ", selectors) + " ";
    }

    private static String linkedEndpoints(DispatchWorkspace workspace,
            List<Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port>> ports, int line, boolean each) {
        var label = ports.getFirst().getValue().route().label();
        var endpoints = new java.util.HashMap<UUID, java.util.Set<String>>();
        for (var entry : ports) {
            var cell = entry.getKey();
            if (!entry.getValue().route().label().equals(label) || !workspace.faceEnabled(cell))
                throw new TranslationError(line, "CHANNEL_SHAPE");
            String face = DispatchWorkspace.BASE_FACE.equals(cell.face()) ? workspace.directions(cell.endpointId()).defaultFace() : cell.face();
            endpoints.computeIfAbsent(cell.endpointId(), unused -> new java.util.TreeSet<>()).add(face);
        }
        var sides = endpoints.values().iterator().next();
        if (endpoints.values().stream().anyMatch(set -> !sides.equals(set)))
            throw new TranslationError(line, "UNSUPPORTED_SIDE");
        var tokens = sides.stream().map(face -> switch (face) {
            case "me", "north" -> "NULL";
            case "up" -> "TOP";
            case "down" -> "BOTTOM";
            case "n" -> "NORTH";
            case "s" -> "SOUTH";
            case "e" -> "EAST";
            case "w" -> "WEST";
            default -> face.toUpperCase(Locale.ROOT);
        }).toList();
        return (each && endpoints.size() > 1 ? "EACH " : "") + quotedLabel(label, line)
            + (tokens.equals(List.of("NULL")) ? "" : " " + String.join(", ", tokens) + " SIDE");
    }

    private static String exportCondition(Program.Expression expression, DispatchWorkspace workspace,
                                          Function<UUID, String> labels, int channel) {
        if (expression instanceof Program.Literal literal && literal.type() == ValueType.BOOL && Boolean.TRUE.equals(literal.value()))
            return null;
        if (!(expression instanceof Program.Operation operation) || operation.arguments().size() != 2
            || !(operation.arguments().get(0) instanceof Program.Read read)
            || !(operation.arguments().get(1) instanceof Program.Literal literal) || literal.type() != read.type()
            || !(literal.value() instanceof Long threshold) || threshold < 0 || read.mark() != null)
            throw new TranslationError(channel, "CARD_UNSUPPORTED");
        String operator = switch (operation.operator()) {
            case EQ -> "=";
            case GT -> ">";
            case GE -> ">=";
            case LT -> "<";
            case LE -> "<=";
            default -> throw new TranslationError(channel, "CARD_UNSUPPORTED");
        };
        var selector = read.selector();
        if (selector.startsWith(STOCK_SELECTOR)) selector = selector.substring(STOCK_SELECTOR.length());
        String resource = switch (read.type()) {
            case ITEM_AMOUNT -> "item:" + resource(selector, channel);
            case FLUID_AMOUNT_MB -> "fluid:" + resource(selector, channel);
            case FE_AMOUNT -> "FE::";
            default -> throw new TranslationError(channel, "CARD_UNSUPPORTED");
        };
        if (read.endpoint() instanceof cn.blockforge.zhizi.access.EndpointRef.Me me)
            return "IF " + quotedLabel(labels.apply(me.dispatcherId()), channel) + " HAS " + operator + " " + threshold + " " + resource + " THEN";
        var endpoint = (cn.blockforge.zhizi.access.EndpointRef.Interface) read.endpoint();
        String label = labels.apply(endpoint.endpointId());
        if (label == null || label.contains("\"")) throw new TranslationError(channel, "UNKNOWN_LABEL");
        String side = endpoint.face() == null ? "" : switch (endpoint.face()) {
            case UP -> " TOP SIDE";
            case DOWN -> " BOTTOM SIDE";
            default -> throw new TranslationError(channel, "UNSUPPORTED_SIDE");
        };
        if (endpoint.face() == null && !workspace.directions(endpoint.endpointId()).defaultFace().equals(DispatchWorkspace.BASE_FACE))
            throw new TranslationError(channel, "CONTACT_FACE_CONFLICT");
        return "IF \"" + label + "\"" + side + " HAS " + operator + " " + threshold + " " + resource + " THEN";
    }

    private static String exportEndpoint(Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port> endpoint, DispatchWorkspace ws,
                                         Function<UUID, String> labels, int channel) {
        var cell = endpoint.getKey();
        var label = quotedLabel(labels.apply(cell.endpointId()), channel);
        if (DispatchWorkspace.MAIN_NETWORK.equals(cell.face())) return label;
        if (!ws.faceEnabled(cell)) throw new TranslationError(channel, "UNKNOWN_LABEL");
        String face = DispatchWorkspace.BASE_FACE.equals(cell.face()) ? ws.directions(cell.endpointId()).defaultFace() : cell.face();
        String side = switch (face) {
            case "up" -> " TOP SIDE";
            case "down" -> " BOTTOM SIDE";
            case "north" -> "";
            default -> throw new TranslationError(channel, "UNSUPPORTED_SIDE");
        };
        return label + side;
    }

    private static String quotedLabel(String label, int channel) {
        if (label == null || label.contains("\"")) throw new TranslationError(channel, "UNKNOWN_LABEL");
        return "\"" + label + "\"";
    }
}
