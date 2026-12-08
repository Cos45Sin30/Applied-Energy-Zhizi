package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.config.ExecutionLimits;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Pure bounded validation. Catalog is supplied by the executing dispatcher, never by a client. */
public interface ProgramValidator {
    Result validate(Program program, Catalog catalog, ExecutionLimits limits);
    interface Catalog {
        boolean supports(ValueType type);
        default UUID dispatcherId() { return null; }
        static Catalog standard(UUID dispatcherId) {
            final boolean chemicals = cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available();
            return new Catalog() {
                public boolean supports(ValueType type) {
                    return type != null && (chemicals || type != ValueType.CHEMICAL_KEY && type != ValueType.CHEMICAL_AMOUNT);
                }
                public UUID dispatcherId() { return dispatcherId; }
            };
        }
    }
    record TransferCells(DispatchWorkspace.Placement source, Map<EndpointRef, DispatchWorkspace.Placement> targets) {
        public TransferCells { targets = Map.copyOf(targets); }
    }
    interface CompiledPlan {
        Program source();
        Map<UUID, Program.Variable> variables();
        Map<UUID, ValueType> expressionTypes();
        Map<UUID, String> expressionPaths();
        List<Program.Rule> orderedRules();
        ExecutionLimits limits();
        UUID dispatcherId();
        default Map<UUID, TransferCells> transferCells() { return Map.of(); }
        default List<Program.Action> actions(UUID ruleId) {
            return orderedRules().stream().filter(r -> r.id().equals(ruleId)).findFirst()
                .map(Program.Rule::actions).orElse(List.of());
        }
    }
    record Diagnostic(String path, String code, String message) {}
    record Result(Optional<CompiledPlan> plan, List<Diagnostic> diagnostics) {
        public Result { diagnostics = List.copyOf(diagnostics); }
    }
}
