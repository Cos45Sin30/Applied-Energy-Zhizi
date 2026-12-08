package cn.blockforge.zhizi.computer.api;

import com.mojang.serialization.Codec;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Immutable internal contract. No AE storage keys, quantities, or client classes. */
public final class ComputerTypes {
    private ComputerTypes() {}
    public record ComputerId(UUID value) { public ComputerId { Objects.requireNonNull(value); } }
    public record HostId(UUID value) { public HostId { Objects.requireNonNull(value); } }
    public record VolumeId(UUID value) { public VolumeId { Objects.requireNonNull(value); } }
    public record OperationId(UUID value) { public OperationId { Objects.requireNonNull(value); } }
    public record TaskId(UUID value) { public TaskId { Objects.requireNonNull(value); } }
    public record DataTypeId(ResourceLocation value) {
        public static final Codec<DataTypeId> CODEC = ResourceLocation.CODEC.xmap(DataTypeId::new, DataTypeId::value);
        public DataTypeId { Objects.requireNonNull(value); }
    }
    public record ProfileId(ResourceLocation value) {
        public static final Codec<ProfileId> CODEC = ResourceLocation.CODEC.xmap(ProfileId::new, ProfileId::value);
        public ProfileId { Objects.requireNonNull(value); }
    }
    public record Revision(long value) {
        public static final Revision ZERO = new Revision(0);
        public Revision { if (value < 0) throw new IllegalArgumentException("negative revision"); }
        public Revision next() { return new Revision(Math.incrementExact(value)); }
    }
    public enum ResultCode {
        OK, OFFLINE, NO_HOST, HOST_CONFLICT, DOMAIN_DENIED, STALE_PROOF, STALE_REVISION,
        CAPACITY_FULL, RETURN_FULL, INSUFFICIENT_MEMORY, INSUFFICIENT_COMPUTE,
        INVALID_RECIPE, BUDGET_YIELD, UNSUPPORTED_BOOK, ALREADY_OWNED,
        INVALID_PROFILE, VOLUME_BUSY, INVALID_SESSION, INVALID_COMMAND, DEFINITION_UNAVAILABLE, RATE_LIMITED, REQUEST_EXPIRED
    }
    public record Result<T>(ResultCode code, Optional<T> value, String detail) {
        public Result { Objects.requireNonNull(code); Objects.requireNonNull(value); Objects.requireNonNull(detail); }
        public static <T> Result<T> refused(ResultCode code) { return new Result<>(code, Optional.empty(), ""); }
    }
    public enum DataCategory { KNOWLEDGE, SOFTWARE, SCORE, LOGIC }
    public enum EncodingMode { SOFTWARE, SCORE, LOGIC }
    public enum TaskState { STARTING, RUNNING, PAUSED, STOPPED, COMPLETED, CANCELLED }
    public record Actor(UUID playerId) { public Actor { Objects.requireNonNull(playerId); } }
    public record DataRef(DataTypeId typeId, Revision revision) {
        public DataRef { Objects.requireNonNull(typeId); Objects.requireNonNull(revision); }
    }
    public record DataEntry(DataTypeId typeId, DataCategory category, String nameRef,
            ResourceLocation iconRef, Revision revision, ResourceLocation sourceDefinition,
            String payloadHash, ResourceLocation payloadRef, UUID owner) {
        public DataEntry {
            Objects.requireNonNull(typeId); Objects.requireNonNull(category); Objects.requireNonNull(nameRef);
            Objects.requireNonNull(iconRef); Objects.requireNonNull(revision); Objects.requireNonNull(sourceDefinition);
            Objects.requireNonNull(payloadHash); Objects.requireNonNull(payloadRef); Objects.requireNonNull(owner);
        }
    }
    /** Index 0..8 is row-major. Empty positions remain empty; never ItemStacks. */
    public record Grid9<T>(List<Optional<T>> cells) {
        public Grid9 { cells = List.copyOf(cells); if (cells.size() != 9) throw new IllegalArgumentException("grid must have nine positions"); }
        public static <T> Grid9<T> empty() { return new Grid9<>(Collections.nCopies(9, Optional.empty())); }
    }
    public record CatalogFilter(String search, Optional<DataCategory> category) {
        public CatalogFilter { Objects.requireNonNull(search); Objects.requireNonNull(category); }
    }
    public record CatalogPage(List<DataEntry> entries, Optional<String> nextCursor, Revision revision, int matchingTypes) {
        public CatalogPage { entries = List.copyOf(entries); Objects.requireNonNull(nextCursor); Objects.requireNonNull(revision); }
        public CatalogPage(List<DataEntry> entries, Optional<String> nextCursor, Revision revision) {
            this(entries, nextCursor, revision, entries.size());
        }
    }
    public record Reservation(UUID token, ComputerId computerId, DataTypeId typeId, OperationId operationId,
            Revision expectedRevision, long mountEpoch) {}
    public static final class ComputerBudget {
        private int remainingWork, remainingCommands;
        public ComputerBudget(int work, int commands) {
            if (work < 0 || commands < 0) throw new IllegalArgumentException("negative budget");
            remainingWork = work; remainingCommands = commands;
        }
        public int remainingWork() { return remainingWork; }
        public int remainingCommands() { return remainingCommands; }
        public boolean takeWork() { if (remainingWork == 0) return false; remainingWork--; return true; }
        public boolean takeCommand() { if (remainingCommands == 0) return false; remainingCommands--; return true; }
    }
    public record Progress(ResultCode code, int workDone, long nextDueTick) {}
    public sealed interface TypedDraft permits SoftwareDraft, ScoreDraft, LogicDraft {
        DataTypeId typeId(); String name(); List<DataRef> refs();
    }
    public record SoftwareDraft(DataTypeId typeId, String name, List<DataRef> refs,
            Map<String, String> parameters, Set<ResourceLocation> requiredFeatures, int memoryRU) implements TypedDraft {
        public SoftwareDraft { refs = List.copyOf(refs); parameters = Map.copyOf(parameters); requiredFeatures = Set.copyOf(requiredFeatures); }
    }
    public record ScoreEvent(int tick, int channel, int note, int velocity, int duration) {}
    public record ScoreDraft(DataTypeId typeId, String name, List<DataRef> refs,
            int beatsPerMinute, List<ScoreEvent> events) implements TypedDraft {
        public ScoreDraft { refs = List.copyOf(refs); events = List.copyOf(events); }
    }
    public record LogicNode(int id, ResourceLocation operation, List<Integer> inputs, Optional<DataRef> reference) {
        public LogicNode { inputs = List.copyOf(inputs); Objects.requireNonNull(reference); }
    }
    public record LogicDraft(DataTypeId typeId, String name, List<DataRef> refs,
            List<LogicNode> nodes) implements TypedDraft {
        public LogicDraft { refs = List.copyOf(refs); nodes = List.copyOf(nodes); }
    }
    public record TaskParameters(Map<String, String> values) { public TaskParameters { values = Map.copyOf(values); } }
    public record TaskSnapshot(TaskId id, DataTypeId typeId, TaskState state, int memoryRU, long completedWork) {}
}
