package cn.blockforge.zhizi.logic;

import java.util.*;

/** First run at now; restart waits one interval. Missed work is never replayed. */
public final class LogicScheduler implements RuleScheduler {
    private final Map<UUID, Long> nextDue = new HashMap<>();
    private final Set<UUID> risingHigh=new HashSet<>();
    private UUID programId;
    private long revision = Long.MIN_VALUE, lastTick = Long.MIN_VALUE;
    private static long after(long now, int interval) {
        return now > Long.MAX_VALUE - interval ? Long.MAX_VALUE : now + interval;
    }
    public void retryLevelTransfer(UUID rule, long now) {
        nextDue.put(rule, after(now, 1));
    }
    @Override public void resetAfterLoad(Program p, long now) {
        resetAfterLoad(p, p.rules().size() <= 64 ? DirectDispatch.rules(p, Map.of()) : List.of(), now);
    }
    public void resetAfterLoad(ProgramValidator.CompiledPlan plan, long now) {
        resetAfterLoad(plan.source(), plan.orderedRules(), now);
    }
    private void resetAfterLoad(Program p, List<Program.Rule> rules, long now) {
        nextDue.clear();risingHigh.clear(); programId = p.programId(); revision = p.revision(); lastTick = now;
        for (var r : rules)
            if (r.trigger() != Program.Trigger.LOGIC_LEVEL && r.intervalTicks() >= 1 && r.intervalTicks() <= 1200) nextDue.put(r.id(), after(now, r.intervalTicks()));
    }
    @Override public List<Program.Rule> due(Program p, long now) {
        if (p == null || p.schemaVersion() != 1 || p.rules().size() > 64) return List.of();
        return due(p,DirectDispatch.rules(p, Map.of()),now);
    }
    private List<Program.Rule> due(Program p,List<Program.Rule> rules,long now) {
        if (lastTick == now) return List.of();
        if (now < lastTick) { resetAfterLoad(p, now); return List.of(); }
        if (!Objects.equals(programId, p.programId()) || revision != p.revision()) {
            nextDue.clear();risingHigh.clear(); programId = p.programId(); revision = p.revision();
        }
        lastTick = now;
        if (!p.enabled()) { nextDue.clear();risingHigh.clear(); return List.of(); }
        List<Program.Rule> due = new ArrayList<>();
        for (var r : rules) {
            if (!r.enabled() || !p.workspace().ruleEnabled(r.id()) || r.intervalTicks() < 1 || r.intervalTicks() > 1200) {
                nextDue.remove(r.id());risingHigh.remove(r.id());continue;
            }
            if (r.trigger() == Program.Trigger.LOGIC_LEVEL) {
                if (now >= nextDue.getOrDefault(r.id(), now)) due.add(r);
                continue;
            }
            long next = nextDue.getOrDefault(r.id(), now);
            if (now >= next) {
                due.add(r);
                // Advance all due rules before evaluation, including those a budget cannot service.
                nextDue.put(r.id(), after(now, r.intervalTicks()));
            }
        }
        due.sort(LogicValidator.RULE_ORDER);
        return List.copyOf(due);
    }
    @Override public Wake wake(ProgramValidator.CompiledPlan plan, Evaluator.Snapshot snapshot,
                               Evaluator evaluator, Evaluator.Budget budget) {
        Objects.requireNonNull(plan); Objects.requireNonNull(snapshot); Objects.requireNonNull(evaluator); Objects.requireNonNull(budget);
        List<ReadyRule> ready = new ArrayList<>(); List<RuleFailure> failures = new ArrayList<>();
        List<Program.Rule> dueRules = due(plan.source(),plan.orderedRules(),snapshot.gameTime());
        for (var rule : dueRules) {
            if (snapshot.programRevision() != plan.source().revision()) {
                failures.add(new RuleFailure(rule.id(), new EvalResult.Error<>("program.revision", "STALE_PROGRAM"))); continue;
            }
            EvalResult<?> condition = evaluator.evaluate(rule.condition(), snapshot, budget);
            if (!(condition instanceof EvalResult.Known<?> k)) { failures.add(new RuleFailure(rule.id(), condition)); continue; }
            if (!(k.value() instanceof Boolean flag)) {
                failures.add(new RuleFailure(rule.id(), new EvalResult.Error<>("rules[" + rule.id() + "].condition", "TYPE_MISMATCH"))); continue;
            }
            if (!flag) {risingHigh.remove(rule.id());continue;}
            if (rule.trigger() == Program.Trigger.LOGIC_LEVEL) nextDue.put(rule.id(), after(snapshot.gameTime(), rule.intervalTicks()));
            if(rule.trigger()==Program.Trigger.RISING&&risingHigh.contains(rule.id()))continue;
            List<ReadyAction> actions = new ArrayList<>(); EvalResult<?> failed = null;
            for (Program.Action action : rule.actions()) {
                if (action instanceof Program.Transfer transfer) {
                    EvalResult<?> amount = evaluator.evaluate(transfer.amountPerRun(), snapshot, budget);
                    if (!(amount instanceof EvalResult.Known<?> ak)) { failed = amount; break; }
                    EvalResult<?> retain = evaluator.evaluate(transfer.retainAtSource(), snapshot, budget);
                    if (!(retain instanceof EvalResult.Known<?> rk)) { failed = retain; break; }
                    if (!LogicValues.valid(transfer.amountType(), ak.value()) || !LogicValues.valid(transfer.amountType(), rk.value())) {
                        failed = new EvalResult.Error<>("actions[" + action.id() + "]", "TYPE_MISMATCH"); break;
                    }
                    long a = LogicValues.amount(ak.value(), transfer.amountType()), r = LogicValues.amount(rk.value(), transfer.amountType());
                    if (a <= 0) { failed = new EvalResult.Error<>("actions[" + action.id() + "].amountPerRun", "INVALID_AMOUNT"); break; }
                    actions.add(new ReadyTransfer(transfer, a, r));
                } else if (action instanceof Program.SetRedstone redstone) {
                    EvalResult<?> level = evaluator.evaluate(redstone.level(), snapshot, budget);
                    if (!(level instanceof EvalResult.Known<?> lk)) { failed = level; break; }
                    if (!LogicValues.valid(ValueType.REDSTONE_LEVEL, lk.value())) {
                        failed = new EvalResult.Error<>("actions[" + action.id() + "].level", "TYPE_MISMATCH"); break;
                    }
                    actions.add(new ReadyRedstone(redstone, LogicValues.redstone(lk.value())));
                }
            }
            // A failing/unavailable action suppresses the whole rule; other rules are independent.
            if (failed != null) failures.add(new RuleFailure(rule.id(), failed));
            else {if(rule.trigger()==Program.Trigger.RISING)risingHigh.add(rule.id());ready.add(new ReadyRule(plan, rule, snapshot, actions));}
        }
        return new Wake(dueRules.stream().map(Program.Rule::id).toList(), ready, failures);
    }
}
