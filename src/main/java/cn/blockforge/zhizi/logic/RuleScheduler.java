package cn.blockforge.zhizi.logic;

import java.util.List;
import java.util.UUID;

/** Stateful per dispatcher. Emits immutable ready actions; it never executes effects. */
public interface RuleScheduler {
    List<Program.Rule> due(Program program, long gameTime);
    void resetAfterLoad(Program program, long currentGameTime);
    Wake wake(ProgramValidator.CompiledPlan plan, Evaluator.Snapshot snapshot, Evaluator evaluator, Evaluator.Budget budget);
    sealed interface ReadyAction permits ReadyTransfer, ReadyRedstone { UUID id(); }
    record ReadyTransfer(Program.Transfer action, long amount, long retain) implements ReadyAction {
        public UUID id() { return action.id(); }
    }
    record ReadyRedstone(Program.SetRedstone action, int level) implements ReadyAction {
        public UUID id() { return action.id(); }
    }
    /** C4 must revalidate snapshot revisions, both epochs and endpoint modes before every effect. */
    record ReadyRule(ProgramValidator.CompiledPlan plan, Program.Rule rule, Evaluator.Snapshot snapshot,
                     List<ReadyAction> actions) {
        public ReadyRule { actions = List.copyOf(actions); }
        public long redstoneLeaseUntilTick(Program.SetRedstone action){
            if(action.pulseTicks()==0)return leaseUntilTick();
            long delta=action.pulseTicks();
            return snapshot.gameTime()>Long.MAX_VALUE-delta?Long.MAX_VALUE:snapshot.gameTime()+delta;
        }
        public long leaseUntilTick() {
            long delta = (long) rule.intervalTicks() + 1;
            return snapshot.gameTime() > Long.MAX_VALUE - delta ? Long.MAX_VALUE : snapshot.gameTime() + delta;
        }
    }
    record RuleFailure(UUID ruleId, EvalResult<?> result) {}
    /** Due IDs include false/unavailable/failed rules, so C4 can revoke their previous leases. */
    record Wake(List<UUID> dueRuleIds, List<ReadyRule> ready, List<RuleFailure> failures) {
        public Wake { dueRuleIds = List.copyOf(dueRuleIds); ready = List.copyOf(ready); failures = List.copyOf(failures); }
    }
}
