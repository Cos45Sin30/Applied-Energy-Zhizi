package cn.blockforge.zhizi.compat.sfm;

import cn.blockforge.zhizi.logic.DispatchWorkspace;
import cn.blockforge.zhizi.logic.ResourceFilter;
import java.util.*;
import java.util.regex.Pattern;
import net.minecraft.resources.ResourceLocation;

/** A parsed script whose labels may be bound after the channels have been reserved. */
public final class SfmRouteDraft {
    private static final Pattern TOKENS = Pattern.compile("\"[^\"]*\"|[^\\s,\"]+|,");
    private static final Pattern COMMENT = Pattern.compile("--(?=(?:[^\\x22]*\\x22[^\\x22]*\\x22)*[^\\x22]*$)");
    private static final Set<String> SIDES = Set.of("TOP", "BOTTOM", "NORTH", "SOUTH", "EAST", "WEST", "FRONT", "BACK", "LEFT", "RIGHT", "NULL");
    public record Binding(String label, List<String> sides, boolean each, int line) {}
    public record Route(int line, DispatchWorkspace.ChannelKind kind, int ticks, boolean pulse, long amount, long retain,
                        ResourceFilter fromFilter, Binding from, List<Binding> destinations, List<ResourceFilter> toFilters,
                        boolean orderedStatements) {}
    public record Plan(String name, List<Route> routes, List<String> labels) {}
    record Type(DispatchWorkspace.ChannelKind kind, ResourceFilter filter) {}
    private record Statement(Binding binding, Type type, long amount, long retain) {
        DispatchWorkspace.ChannelKind kind() { return type == null ? DispatchWorkspace.ChannelKind.ITEM : type.kind(); }
        ResourceFilter filter() { return type == null ? ResourceFilter.EMPTY : type.filter(); }
    }

    private SfmRouteDraft() {}

    public static Plan parse(List<String> script) {
        return parse(script, binding -> {});
    }

    public static Plan parse(List<String> script, java.util.function.Consumer<Binding> checkBinding) {
        String name = "";
        var routes = new ArrayList<Route>();
        var labels = new LinkedHashSet<String>();
        var errors = new ArrayList<SfmChannels.TranslationError>();
        int start = 0, interval = 20;
        int blockErrors = 0;
        boolean pulse = false, orderedStatements = false;
        var active = new ArrayList<Statement>();
        var outputs = new LinkedHashMap<Statement, List<Statement>>();
        for (int index = 0; index < script.size(); index++) {
            int line = index + 1;
            var words = tokens(script.get(index));
            if (words.isEmpty()) continue;
            try {
                switch (upper(words.getFirst())) {
                    case "NAME" -> {
                        if (words.size() != 2 || !words.get(1).startsWith("\"") || start != 0 || !routes.isEmpty())
                            throw error(line, "NAME");
                        name = unquote(words.get(1), line);
                    }
                    case "EVERY" -> {
                        if (start != 0) errors.add(error(start, "TRUNCATED"));
                        start = line;
                        blockErrors = errors.size();
                        active.clear();
                        outputs.clear();
                        orderedStatements = false;
                        if (!upper(words.getLast()).equals("DO")) throw error(line, "TIMER");
                        pulse = words.size() == 4 && upper(words.get(1)).equals("REDSTONE") && upper(words.get(2)).equals("PULSE");
                        if (pulse) interval = 1;
                        else {
                            if (words.size() != 3 && words.size() != 4) throw error(line, "TIMER");
                            long ticks = words.size() == 3 ? 1 : number(words.get(1), line);
                            interval = switch (upper(words.get(words.size() - 2))) {
                                case "TICK", "TICKS" -> ticks <= 1200 ? (int) ticks : 0;
                                case "SECOND", "SECONDS" -> ticks <= 60 ? (int) ticks * 20 : 0;
                                default -> 0;
                            };
                            if (interval < 1) throw error(line, "TIMER");
                        }
                    }
                    case "INPUT" -> {
                        var parsed = statement(words, line, "FROM", true);
                        if (start == 0) throw error(line, "INPUT");
                        orderedStatements |= !outputs.isEmpty();
                        active.add(parsed);
                        outputs.put(parsed, new ArrayList<>());
                        checkBinding.accept(parsed.binding());
                    }
                    case "OUTPUT" -> {
                        var output = statement(words, line, "TO", false);
                        if (start != 0 && active.isEmpty() && errors.size() > blockErrors) break;
                        if (start == 0 || active.isEmpty()) throw error(line, "OUTPUT");
                        var kind = output.type() == null
                            ? active.stream().anyMatch(input -> input.kind() == DispatchWorkspace.ChannelKind.ITEM)
                                ? DispatchWorkspace.ChannelKind.ITEM : active.getFirst().kind()
                            : output.kind();
                        var sources = active.stream().filter(input -> input.kind() == kind).toList();
                        if (sources.isEmpty()) throw error(line, "OUTPUT_RESOURCE");
                        for (var source : sources) outputs.get(source).add(output);
                        checkBinding.accept(output.binding());
                    }
                    case "FORGET" -> {
                        if (start == 0) throw error(line, "FORGET");
                        orderedStatements = true;
                        if (words.size() == 1) active.clear();
                        else {
                            var forgotten = forgottenLabels(words, line);
                            active.removeIf(input -> forgotten.contains(input.binding().label()));
                        }
                    }
                    case "END" -> {
                        int header = start;
                        boolean incomplete = outputs.values().stream().allMatch(List::isEmpty);
                        boolean alreadyInvalid = errors.size() > blockErrors;
                        if (start == 0 || words.size() != 1 || incomplete && !alreadyInvalid) {
                            start = 0;
                            throw error(line, "END");
                        }
                        start = 0;
                        if (alreadyInvalid) break;
                        for (var entry : outputs.entrySet()) {
                            var input = entry.getKey();
                            var destinations = entry.getValue();
                            if (destinations.isEmpty()) continue;
                            if (orderedStatements && destinations.size() > 1
                                && (input.amount() != Long.MAX_VALUE || input.retain() != 0)) {
                                errors.add(error(input.binding().line(), "SHARED_INPUT_LIMIT"));
                                continue;
                            }
                            labels.add(input.binding().label());
                            destinations.forEach(output -> labels.add(output.binding().label()));
                            routes.add(new Route(orderedStatements ? input.binding().line() : header,
                                input.kind(), interval, pulse, input.amount(), input.retain(), input.filter(),
                                input.binding(), destinations.stream().map(Statement::binding).toList(),
                                destinations.stream().map(Statement::filter).toList(), orderedStatements));
                        }
                    }
                    default -> throw error(line, "UNSUPPORTED_STATEMENT");
                }
            } catch (SfmChannels.TranslationError invalid) {
                errors.add(invalid);
            }
        }
        if (start != 0) errors.add(error(start, "TRUNCATED"));
        SfmChannels.TranslationError.throwIfAny(errors);
        if (routes.isEmpty()) throw error(1, "EMPTY");
        return new Plan(name, List.copyOf(routes), List.copyOf(labels));
    }

    private static Set<String> forgottenLabels(List<String> words, int line) {
        var labels = new HashSet<String>();
        for (int index = 1; index < words.size(); index++) {
            String word = words.get(index);
            if (word.equals(",") != (index % 2 == 0)) throw error(line, "FORGET");
            if (!word.equals(",")) labels.add(unquote(word, line));
        }
        return labels;
    }

    public static List<List<Integer>> channelGroups(Plan plan) {
        var groups = new ArrayList<List<Integer>>();
        var primary = new LinkedHashMap<DispatchWorkspace.ChannelKind, List<Integer>>();
        for (int i = 0; i < plan.routes().size(); i++) {
            var route = plan.routes().get(i);
            int match = -1;
            for (int j = 0; j < groups.size(); j++) {
                if (groups.get(j).stream().allMatch(previous -> canShare(
                        plan.routes().get(previous), route, binding -> Set.of(binding.label())))) {
                    match = j;
                    break;
                }
            }
            if (match >= 0) {
                groups.get(match).add(i);
            } else {
                var group = new ArrayList<>(List.of(i));
                groups.add(group);
                primary.putIfAbsent(route.kind(), group);
            }
        }
        var result = new ArrayList<List<Integer>>();
        primary.values().forEach(group -> result.add(List.copyOf(group)));
        for (var group : groups) if (!primary.containsValue(group)) result.add(List.copyOf(group));
        return List.copyOf(result);
    }

    public static <K> boolean canShare(Route first, Route second, java.util.function.Function<Binding, Set<K>> resolve) {
        if (first.kind() != second.kind()) return false;
        var firstInput = resolve.apply(first.from());
        var secondInput = resolve.apply(second.from());
        if (!Collections.disjoint(firstInput, secondInput)) return false;
        for (int left = 0; left < first.destinations().size(); left++) {
            var leftBinding = first.destinations().get(left);
            var leftOutput = resolve.apply(leftBinding);
            if (!Collections.disjoint(leftOutput, secondInput)) return false;
            for (int right = 0; right < second.destinations().size(); right++) {
                var rightBinding = second.destinations().get(right);
                if (!Collections.disjoint(leftOutput, resolve.apply(rightBinding))
                    && (first.ticks() != second.ticks() || first.pulse() != second.pulse()
                        || !leftBinding.equals(rightBinding)
                        || !first.toFilters().get(left).equals(second.toFilters().get(right)))) return false;
            }
        }
        return second.destinations().stream()
            .noneMatch(binding -> !Collections.disjoint(firstInput, resolve.apply(binding)));
    }

    public static Set<String> labels(Route route) {
        var labels = new HashSet<String>();
        labels.add(route.from().label());
        route.destinations().forEach(binding -> labels.add(binding.label()));
        return labels;
    }

    public static List<String> labelsIn(List<String> script) {
        var labels = new LinkedHashSet<String>();
        for (String line : script) {
            var words = tokens(line);
            if (words.isEmpty()) continue;
            var operation = upper(words.getFirst());
            if (!operation.equals("INPUT") && !operation.equals("OUTPUT")) continue;
            String marker = operation.equals("INPUT") ? "FROM" : "TO";
            for (int i = 1; i < words.size() - 1; i++) {
                if (!upper(words.get(i)).equals(marker)) continue;
                int label = i + (upper(words.get(i + 1)).equals("EACH") ? 2 : 1);
                if (label < words.size()) {
                    try { labels.add(unquote(words.get(label), 1)); }
                    catch (SfmChannels.TranslationError invalid) { /* The parser reports the original source line. */ }
                }
                break;
            }
        }
        return List.copyOf(labels);
    }

    private static Statement statement(List<String> words, int line, String preposition, boolean input) {
        int split = -1;
        for (int i = 1; i < words.size(); i++) if (upper(words.get(i)).equals(preposition)) { split = i; break; }
        if (split < 0 || split + 1 >= words.size()) throw error(line, preposition);
        int cursor = 1;
        long amount = Long.MAX_VALUE, retain = 0;
        if (input && cursor < split && words.get(cursor).matches("[0-9]+")) {
            amount = number(words.get(cursor++), line);
            if (amount == 0) throw error(line, "AMOUNT");
        }
        if (input && cursor < split && upper(words.get(cursor)).equals("RETAIN")) {
            cursor++;
            if (cursor >= split) throw error(line, "AMOUNT");
            retain = number(words.get(cursor++), line);
        }
        Type type = cursor == split ? null
            : resources(words.subList(cursor, split), line, amount != Long.MAX_VALUE || retain != 0);
        cursor = split + 1;
        boolean each = upper(words.get(cursor)).equals("EACH");
        if (each) cursor++;
        if (cursor >= words.size()) throw error(line, "LABEL");
        String label = unquote(words.get(cursor++), line);
        if (words.size() - cursor == 2 && upper(words.get(cursor)).equals("EACH") && upper(words.getLast()).equals("SIDE"))
            return new Statement(new Binding(label, List.of(DispatchWorkspace.BASE_FACE), each, line), type, amount, retain);
        var sides = new ArrayList<String>();
        if (cursor < words.size()) {
            if (!upper(words.getLast()).equals("SIDE")) throw error(line, "SIDE");
            for (int j = cursor; j < words.size() - 1; j++) {
                String value = upper(words.get(j));
                if ((j - cursor) % 2 == 1 ? !value.equals(",") : !SIDES.contains(value)) throw error(line, "SIDE");
                if (!value.equals(",")) sides.add(face(value));
            }
            if (sides.isEmpty() || sides.size() > 6 || new HashSet<>(sides).size() != sides.size()
                || words.get(words.size() - 2).equals(",")) throw error(line, "SIDE");
        } else sides.add(DispatchWorkspace.BASE_FACE);
        return new Statement(new Binding(label, List.copyOf(sides), each, line), type, amount, retain);
    }

    private static List<String> tokens(String line) {
        String content = uncommented(line);
        var matcher = TOKENS.matcher(content);
        var words = new ArrayList<String>();
        while (matcher.find()) {
            String word = matcher.group();
            int wildcardEnd = word.lastIndexOf("::") + 2;
            if (wildcardEnd > 1 && wildcardEnd < word.length()
                && Set.of("FROM", "TO").contains(upper(word.substring(wildcardEnd)))) {
                words.add(word.substring(0, wildcardEnd));
                words.add(word.substring(wildcardEnd));
            } else words.add(word);
        }
        return words;
    }

    static Type resources(String text, int line, boolean bounded) {
        return resources(tokens(text), line, bounded);
    }

    private static Type resources(List<String> words, int line, boolean bounded) {
        DispatchWorkspace.ChannelKind kind = null;
        var groups = new ArrayList<ResourceFilter.Group>();
        boolean wildcard = false;
        int index = 0;
        while (index < words.size()) {
            int start = index;
            while (index < words.size() && !words.get(index).equals(",") && !upper(words.get(index)).equals("OR")) index++;
            var selection = resourceSelection(words.subList(start, index), line);
            if (kind != null && kind != selection.kind()) throw error(line, "MIXED_RESOURCE_TYPES");
            kind = selection.kind();
            wildcard |= selection.filter().empty();
            groups.addAll(selection.filter().groups());
            if (index < words.size() && words.get(index++).equals(",") && index < words.size() && bounded)
                throw error(line, "PER_RESOURCE_LIMIT");
        }
        if (kind == null || wildcard && !groups.isEmpty()) throw error(line, "RESOURCE");
        if (groups.size() > ResourceFilter.MAX_GROUPS) throw error(line, "RESOURCE_FILTER_LIMIT");
        return new Type(kind, new ResourceFilter(List.copyOf(new LinkedHashSet<>(groups))));
    }

    private static Type resourceSelection(List<String> words, int line) {
        if (words.isEmpty()) throw error(line, "RESOURCE");
        int with = upper(words.getFirst()).equals("WITH") ? 0
            : words.size() > 1 && upper(words.get(1)).equals("WITH") ? 1 : -1;
        if (with < 0) {
            if (words.size() != 1) throw error(line, "RESOURCE");
            return type(unquote(words.getFirst(), line), line);
        }
        var base = with == 0 ? new Type(DispatchWorkspace.ChannelKind.ITEM, ResourceFilter.EMPTY)
            : type(words.getFirst(), line);
        int tagIndex = with + 1;
        boolean named = tagIndex < words.size() && upper(words.get(tagIndex)).equals("TAG");
        if (named) tagIndex++;
        if (tagIndex != words.size() - 1 || !base.filter().empty() || base.kind() == DispatchWorkspace.ChannelKind.ENERGY)
            throw error(line, "RESOURCE");
        String tag = words.get(tagIndex);
        if (tag.startsWith("#")) tag = tag.substring(1);
        else if (!named) throw error(line, "RESOURCE");
        return new Type(base.kind(), new ResourceFilter(List.of(new ResourceFilter.Group(null, "#" + resource(tag, line), ""))));
    }
    static String uncommented(String line) { return COMMENT.split(line, 2)[0]; }
    private static String upper(String value) { return value.toUpperCase(Locale.ROOT); }
    private static String unquote(String token, int line) {
        String value = token.startsWith("\"") ? token.substring(1, token.length() - 1) : token;
        if (value.isBlank() || value.length() > 64 || value.codePoints().anyMatch(Character::isISOControl)) throw error(line, "LABEL");
        return value;
    }
    private static long number(String value, int line) {
        try {
            if (!value.matches("[0-9]{1,18}")) throw error(line, "AMOUNT");
            return Long.parseLong(value);
        } catch (NumberFormatException invalid) { throw error(line, "AMOUNT"); }
    }
    private static String resource(String value, int line) {
        var resource = ResourceLocation.tryParse(value);
        if (resource == null || !value.contains(":") || value.length() > 128) throw error(line, "RESOURCE");
        return resource.toString();
    }
    private static String face(String side) {
        return switch (side) {
            case "TOP" -> "up";
            case "BOTTOM" -> "down";
            case "NORTH" -> "n";
            case "SOUTH" -> "s";
            case "EAST" -> "e";
            case "WEST" -> "w";
            case "NULL" -> DispatchWorkspace.BASE_FACE;
            default -> side.toLowerCase(Locale.ROOT);
        };
    }
    private static Type type(String token, int line) {
        String value = token.toLowerCase(Locale.ROOT);
        if (value.startsWith("sfm:")) value = value.substring(4);
        if (value.equals("fe:")) return new Type(DispatchWorkspace.ChannelKind.ENERGY, ResourceFilter.EMPTY);
        var kind = DispatchWorkspace.ChannelKind.ITEM;
        int split = value.indexOf(':');
        if (split < 0) throw error(line, "RESOURCE");
        if (value.chars().filter(c -> c == ':').count() == 2) {
            kind = switch (value.substring(0, split)) {
                case "item" -> DispatchWorkspace.ChannelKind.ITEM;
                case "fluid" -> DispatchWorkspace.ChannelKind.FLUID;
                case "fe", "forge_energy" -> DispatchWorkspace.ChannelKind.ENERGY;
                case "gas", "chemical" -> DispatchWorkspace.ChannelKind.CHEMICAL;
                default -> throw error(line, "RESOURCE");
            };
            value = value.substring(split + 1);
            if (value.equals(":")) return new Type(kind, ResourceFilter.EMPTY);
        }
        return new Type(kind, new ResourceFilter(List.of(), List.of(), List.of(resource(value, line))));
    }
    private static SfmChannels.TranslationError error(int line, String reason) {
        return new SfmChannels.TranslationError(line, reason);
    }
}
