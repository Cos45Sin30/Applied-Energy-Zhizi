package cn.blockforge.zhizi.computer.core;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/** Builds a document from references that the server resolved in the selected data network. */
public final class ComputerComposition {
    public static final int CELL_COUNT = 16;
    private static final int[] NOTES = {60, 64, 67, 72};
    private ComputerComposition() {}

    public record Input(int position, DataRef reference, TypedDraft document) {}

    public static TypedDraft compose(EncodingMode mode, DataTypeId type, String name,
                                     TypedDraft previous, List<Input> supplied) {
        if (supplied.size() > CELL_COUNT || supplied.isEmpty() && previous == null) {
            throw new IllegalArgumentException("PROGRAM_INPUTS");
        }
        var inputs = supplied.stream().sorted(Comparator.comparingInt(Input::position)).toList();
        var positions = new HashSet<Integer>();
        var references = new LinkedHashSet<DataRef>();
        if (previous != null) references.addAll(previous.refs());
        for (var input : inputs) {
            if (input.position() < 0 || input.position() >= CELL_COUNT || !positions.add(input.position())) {
                throw new IllegalArgumentException("PROGRAM_INPUTS");
            }
            references.add(input.reference());
            if (compatible(mode, input.document())) references.addAll(input.document().refs());
        }
        if (references.stream().anyMatch(reference -> reference.typeId().equals(type))) {
            throw new IllegalArgumentException("PROGRAM_SELF_REFERENCE");
        }
        if (previous != null && (!compatible(mode, previous) || !previous.typeId().equals(type))) {
            throw new IllegalArgumentException("MODE");
        }
        var refs = List.copyOf(references);
        var draft = switch (mode) {
            case SOFTWARE -> software(type, name, refs, (SoftwareDraft) previous, inputs);
            case SCORE -> score(type, name, refs, (ScoreDraft) previous, inputs);
            case LOGIC -> logic(type, name, refs, (LogicDraft) previous, inputs);
        };
        TypedDocumentCodec.validate(draft);
        return draft;
    }

    private static boolean compatible(EncodingMode mode, TypedDraft document) {
        return switch (mode) {
            case SOFTWARE -> document instanceof SoftwareDraft;
            case SCORE -> document instanceof ScoreDraft;
            case LOGIC -> document instanceof LogicDraft;
        };
    }

    private static SoftwareDraft software(DataTypeId type, String name, List<DataRef> refs,
                                          SoftwareDraft previous, List<Input> inputs) {
        if (previous != null && inputs.isEmpty()) {
            return new SoftwareDraft(type, name, refs, previous.parameters(), previous.requiredFeatures(), previous.memoryRU());
        }
        var sources = new ArrayList<SoftwareDraft>();
        if (previous != null) sources.add(previous);
        for (var input : inputs) if (input.document() instanceof SoftwareDraft software) sources.add(software);
        long duration = 0;
        int memory = 0;
        Set<ResourceLocation> features = new HashSet<>();
        for (var source : sources) {
            duration += Integer.parseInt(source.parameters().getOrDefault("duration", "200"));
            memory += source.memoryRU();
            features.addAll(source.requiredFeatures());
        }
        return new SoftwareDraft(type, name, refs,
            Map.of("behavior", "finite_counter", "duration", Long.toString(duration == 0 ? 200 : duration)),
            features, Math.max(1, memory));
    }

    private static ScoreDraft score(DataTypeId type, String name, List<DataRef> refs,
                                    ScoreDraft previous, List<Input> inputs) {
        var events = new ArrayList<ScoreEvent>();
        int bpm = previous == null ? 120 : previous.beatsPerMinute();
        boolean hasTempo = previous != null;
        int offset = 0;
        if (previous != null) {
            events.addAll(previous.events());
            offset = duration(previous.events());
        }
        var raw = new ArrayList<Input>();
        for (var input : inputs) {
            if (input.document() instanceof ScoreDraft part) {
                if (!hasTempo) {
                    bpm = part.beatsPerMinute();
                    hasTempo = true;
                }
                for (var note : part.events()) {
                    events.add(new ScoreEvent(offset + note.tick(), note.channel(), note.note(), note.velocity(), note.duration()));
                }
                offset += duration(part.events());
            } else raw.add(input);
        }
        for (var input : raw) {
            int row = input.position() / 4;
            int column = input.position() % 4;
            events.add(new ScoreEvent(offset + column * 12, row, NOTES[row], 100, 12));
        }
        events.sort(Comparator.comparingInt(ScoreEvent::tick));
        return new ScoreDraft(type, name, refs, bpm, events);
    }

    private static int duration(List<ScoreEvent> events) {
        return events.stream().mapToInt(note -> note.tick() + note.duration()).max().orElse(0);
    }

    private static LogicDraft logic(DataTypeId type, String name, List<DataRef> refs,
                                    LogicDraft previous, List<Input> inputs) {
        if (previous != null && inputs.isEmpty()) return new LogicDraft(type, name, refs, previous.nodes());
        var nodes = new ArrayList<LogicNode>();
        int result = previous == null ? -1 : importNodes(nodes, previous);
        for (var input : inputs) {
            int operand;
            if (input.document() instanceof LogicDraft part) operand = importNodes(nodes, part);
            else {
                operand = nodes.size();
                nodes.add(new LogicNode(operand, ResourceLocation.parse("zhizi:dataref"), List.of(), Optional.of(input.reference())));
            }
            if (result == -1) result = operand;
            else {
                nodes.add(new LogicNode(nodes.size(), ResourceLocation.parse("zhizi:and"), List.of(result, operand), Optional.empty()));
                result = nodes.size() - 1;
            }
            if (nodes.size() > 64) throw new IllegalArgumentException("NODE_LIMIT");
        }
        return new LogicDraft(type, name, refs, nodes);
    }

    private static int importNodes(List<LogicNode> nodes, LogicDraft source) {
        Map<Integer, Integer> identifiers = new HashMap<>();
        int next = nodes.size();
        for (var node : source.nodes()) identifiers.put(node.id(), next++);
        for (var node : source.nodes()) {
            nodes.add(new LogicNode(identifiers.get(node.id()), node.operation(),
                node.inputs().stream().map(identifiers::get).toList(), node.reference()));
        }
        return nodes.size() - 1;
    }
}
