package cn.blockforge.zhizi.logic;

import java.util.Map;
import java.util.UUID;

/** Pure engine boundary. C4 produces immutable read results and performs its own fresh gates. */
public interface Evaluator {
    EvalResult<?> evaluate(Program.Expression expression, Snapshot snapshot, Budget budget);
    record Snapshot(long gameTime, long programRevision, long membershipRevision,
                    long primaryEpoch, long secondaryEpoch, long policyRevision,
                    Map<UUID, EvalResult<?>> values, Map<UUID, UUID> endpointInstances,
                    Map<UUID, Long> endpointModeRevisions) {
        public Snapshot {
            values = Map.copyOf(values); endpointInstances = Map.copyOf(endpointInstances);
            endpointModeRevisions = Map.copyOf(endpointModeRevisions);
        }
        /** B constructor retained; new production callers must pass both epochs and mode revisions. */
        public Snapshot(long time, long program, long membership, long epoch,
                        Map<UUID, EvalResult<?>> values, Map<UUID, UUID> instances) {
            this(time, program, membership, epoch, epoch, 0, values, instances, Map.of());
        }
        @Deprecated public long gridEpoch() { return primaryEpoch; }
    }
    /** The engine charges before calling this boundary. No resource writes are permitted. */
    @FunctionalInterface interface ReadResolver {
        EvalResult<?> read(Program.Read read, Snapshot snapshot, Budget budget);
    }
    interface Budget {
        boolean consumeStep();
        default boolean consumeCapability() { return false; }
        default boolean consumeScannedSlot() { return false; }
        /** Bounded runtime budgets report whether a transaction can reserve its commit calls. */
        default boolean hasCapabilityCalls(int count) { return true; }
    }
    /** Single-dispatcher budget; an outer C4 world budget can wrap/forward these methods. */
    final class LimitedBudget implements Budget {
        private int steps, calls, slots;
        public LimitedBudget(int steps, int calls, int slots) {
            this.steps = Math.max(0, Math.min(1024, steps));
            this.calls = Math.max(0, Math.min(64, calls));
            this.slots = Math.max(0, Math.min(128, slots));
        }
        public boolean consumeStep() { if (steps == 0) return false; steps--; return true; }
        public boolean consumeCapability() { if (calls == 0) return false; calls--; return true; }
        public boolean hasCapabilityCalls(int count) { return calls >= count; }
        public boolean consumeScannedSlot() { if (slots == 0) return false; slots--; return true; }
        public int remainingSteps() { return steps; }
        public int remainingCalls() { return calls; }
        public int remainingSlots() { return slots; }
    }
}
