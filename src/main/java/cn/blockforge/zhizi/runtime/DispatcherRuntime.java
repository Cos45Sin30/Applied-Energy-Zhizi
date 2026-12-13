package cn.blockforge.zhizi.runtime;

import cn.blockforge.zhizi.access.*;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.logic.*;
import cn.blockforge.zhizi.transfer.*;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;

/** One loaded dispatcher cycle. The only evaluator/scheduler/transfer service instance for that host. */
public final class DispatcherRuntime implements AutoCloseable {
    public record Diagnostic(long gameTime,String code,UUID ruleId) { }
    public enum TransferFailure { INSERT_BLOCKED, EXTRACT_BLOCKED }
    private record PortState(TransferFailure failure, long tick, long expiresAt) {}
    private record RouteQuota(int channel, int block, UUID device) {}
    private final DispatcherBlockEntity host;private final ServerLevel level;
    private final WorldTransferService transfers;private final WorldRedstoneAccess redstone;
    private final LogicChannelRuntime logicChannels;
    private final LogicScheduler scheduler=new LogicScheduler();
    private final ArrayDeque<TransferReceipt> receipts=new ArrayDeque<>();
    private final ArrayDeque<Diagnostic> diagnostics=new ArrayDeque<>();
    private final Map<UUID,Integer> rotation=new HashMap<>();
    private final Map<DispatchWorkspace.Placement, PortState> portStates = new HashMap<>();
    private ProgramValidator.CompiledPlan evaluatedPlan;private LogicEvaluator evaluator;
    private Set<EndpointRef> programReferences=Set.of();
    private List<Program.Read> redstoneReads=List.of();
    private final Map<UUID,Set<EndpointRef>> ruleReferences=new HashMap<>();
    private WorldTransferService.Frame frame;
    private Evaluator.Budget sensors;
    private boolean online,closed;private long lastWake=Long.MIN_VALUE,lastObserved=Long.MIN_VALUE;
    public DispatcherRuntime(ServerLevel level,DispatcherBlockEntity host){
        this.level=level;this.host=host;
        transfers=new WorldTransferService(level,host,()->host.programs().revision());
        redstone=new WorldRedstoneAccess(level,host,transfers);
        logicChannels=new LogicChannelRuntime(level,transfers,redstone);
    }
    public UUID instanceId(){return host.instanceId();}
    /** Called from the existing C1 service tick after the finite AE pump. Does not execute an early frame. */
    public void tick(){if(!closed)WorldRuntimeQueue.register(level,this);}
    public List<TransferReceipt> recentReceipts(){return List.copyOf(receipts);}
    public List<Diagnostic> diagnostics(){return List.copyOf(diagnostics);}
    public Map<DispatchWorkspace.Placement, TransferFailure> transferFailures() {
        var failures = new LinkedHashMap<DispatchWorkspace.Placement, TransferFailure>();
        long now = level.getGameTime();
        for (var entry : portStates.entrySet()) {
            var state = entry.getValue();
            if (state.failure() != null && now >= state.tick() && now < state.expiresAt())
                failures.put(entry.getKey(), state.failure());
        }
        return failures;
    }

    private void observe(ProgramValidator.TransferCells cells, WorldTransferService.PortObservation observation,
            long now, long expiresAt) {
        boolean inserting = observation.mode() == DispatchWorkspace.IoMode.INSERT;
        var cell = inserting ? cells.targets().get(observation.endpoint()) : cells.source();
        if (cell == null) return;
        var previous = portStates.get(cell);
        // A cell shared by multiple routes is blocked only if all evidence from this tick indicates failure.
        if (!observation.accepted() && previous != null && previous.tick() == now && previous.failure() == null) return;
        var failure = observation.accepted() ? null : inserting ? TransferFailure.INSERT_BLOCKED : TransferFailure.EXTRACT_BLOCKED;
        portStates.put(cell, new PortState(failure, now, expiresAt));
    }
    private void diagnostic(String code,UUID rule){
        diagnostics.addLast(new Diagnostic(level.getGameTime(),code,rule));while(diagnostics.size()>256)diagnostics.removeFirst();
    }
    private void record(Collection<TransferReceipt> actual){for(var receipt:actual){receipts.addLast(receipt);while(receipts.size()>256)receipts.removeFirst();}}
    public void programChanged(){
        redstone.clear();logicChannels.clear();evaluatedPlan=null;evaluator=null;online=false;rotation.clear();
        portStates.clear();
        host.programs().compiled().ifPresent(plan->scheduler.resetAfterLoad(plan,level.getGameTime()));
    }
    public void suspend(){
        redstone.clear();logicChannels.clear();online=false;
        portStates.clear();
        host.programs().compiled().ifPresent(plan->scheduler.resetAfterLoad(plan,level.getGameTime()));
    }
    public void wake(Evaluator.Budget budget){
        if(closed)return;long now=level.getGameTime();lastWake=now;
        if(now<lastObserved)suspend();lastObserved=now;
        try {
            if(!host.runtimeGate()){suspend();return;}
            record(transfers.retryPending(budget));
            var plan=host.runtimePlan();
            if(plan==null||!host.programs().enabled()){redstone.clear();logicChannels.clear();portStates.clear();online=false;return;}
            if(evaluatedPlan!=plan){
                portStates.clear();
                var references = new LinkedHashSet<>(references(plan.source(), plan.orderedRules()));
                var workspace = plan.source().workspace();
                for (var entry : workspace.logic().entrySet()) {
                    references.add(workspace.endpoint(entry.getKey()));
                    if (entry.getValue() instanceof LogicChannel.Detector detector && detector.other() != null)
                        references.add(workspace.endpoint(detector.other()));
                    if (entry.getValue() instanceof LogicChannel.Trigger trigger && trigger.supply() != null)
                        references.add(workspace.endpoint(trigger.supply()));
                }
                programReferences = Set.copyOf(references);redstoneReads=redstoneReads(plan.source(),plan.orderedRules());ruleReferences.clear();
                for (var rule : plan.orderedRules()) {
                    var refs = new HashSet<>(actionRefs(rule));
                    if (rule.actions().size() == 1 && rule.actions().getFirst() instanceof Program.Transfer transfer
                        && plan.transferCells().containsKey(transfer.id())) {
                        refs.removeAll(transfer.targets());
                        refs.addAll(transfer.sources());
                    }
                    ruleReferences.put(rule.id(), Set.copyOf(refs));
                }
            }
            if(!online||evaluatedPlan!=plan){
                scheduler.resetAfterLoad(plan,now);evaluatedPlan=plan;online=true;
                evaluator=new LogicEvaluator(plan,(read,snapshot,b)->{
                    if (read.selector().startsWith(LogicChannel.SIGNAL_PREFIX)) return logicChannels.read(read, frame);
                    if(WorldRedstoneAccess.isRedstoneRead(read))
                        return redstone.read(read,snapshot,frame.context());
                    var prefix = cn.blockforge.zhizi.compat.sfm.SfmChannels.STOCK_SELECTOR;
                    if (read.selector().startsWith(prefix)) {
                        var stock = new Program.Read(read.id(), read.endpoint(), read.type(),
                            read.selector().substring(prefix.length()), read.mark());
                        return transfers.read(stock, snapshot, frame.context(), sensors);
                    }
                    return transfers.read(read,snapshot,frame.context(),b);
                });
            }
            frame=transfers.frame(host.ownerId().orElse(null),programReferences);
            sensors = FairRuntimeQueue.detectionBudget(budget);
            logicChannels.sample(plan.source().workspace(), frame, sensors);
            logicChannels.actions(frame, budget, host);
            var wake=scheduler.wake(plan,frame.snapshot(),evaluator,budget);
            var orderedTransferBudget = FairRuntimeQueue.orderedScriptTransfers(budget);
            var quotas = new HashMap<RouteQuota, WorldTransferService.TransferQuota>();
            var mainLimits = new HashMap<DispatchWorkspace.Placement, WorldTransferService.TransferQuota>();
            var groupQuotas = new HashMap<DispatchWorkspace.Placement, WorldTransferService.GroupQuotas>();
            for(var due:wake.dueRuleIds())redstone.revokeRule(due);
            for(var failure:wake.failures())diagnostic(failure.result().toString(),failure.ruleId());
            for(var ready:wake.ready()){
                var actions=ruleReferences.getOrDefault(ready.rule().id(),Set.of());
                if(!redstone.fresh(frame.context(),actions)){diagnostic("READY_RULE_GATE_REJECTED",ready.rule().id());continue;}
                for(var action:ready.actions()){
                    if(!redstone.fresh(frame.context(),actions)){
                        redstone.revokeRule(ready.rule().id());diagnostic("MID_RULE_GATE_REJECTED",ready.rule().id());break;
                    }
                    if(action instanceof RuleScheduler.ReadyTransfer transfer){
                        // Equivalent list permutation only; rule/action IDs and C4 operation IDs are unchanged.
                        var original=transfer.action();int cursor=rotation.getOrDefault(original.id(),0);
                        var explicit=plan.source().rules().contains(ready.rule());
                        var rotated=!explicit?original:new Program.Transfer(original.id(),original.amountType(),original.selector(),original.amountPerRun(),original.retainAtSource(),
                            rotate(original.sources(),cursor),rotate(original.targets(),cursor),original.firstSlot(),original.lastSlot(),original.priority(),original.mark(),
                            original.sourceFilter(), original.targetFilter());
                        rotation.put(original.id(),cursor==Integer.MAX_VALUE?0:cursor+1);
                        var rotatedReady=new RuleScheduler.ReadyTransfer(rotated,transfer.amount(),transfer.retain());
                        var cells = plan.transferCells().get(transfer.id());
                        var source = cells == null ? null : plan.source().workspace().port(cells.source());
                        var route = source == null ? null : source.route();
                        WorldTransferService.TransferQuota quota = null;
                        if (source != null && source.amount() != Long.MAX_VALUE
                            && (route != null || DispatchWorkspace.MAIN_NETWORK.equals(cells.source().face()))) {
                            var key = new RouteQuota(cells.source().channel(), route == null ? 0 : route.block(),
                                route != null && route.sharedInput() ? null : cells.source().endpointId());
                            quota = quotas.computeIfAbsent(key, unused -> new WorldTransferService.TransferQuota(source.amount()));
                            if (quota.exhausted()) continue;
                        }
                        var transferBudget = route == null ? budget : orderedTransferBudget;
                        Map<EndpointRef, WorldTransferService.TransferQuota> targetQuotas = Map.of();
                        var groupLimits = new WorldTransferService.GroupLimits(null, Map.of());
                        if (cells != null) {
                            var workspace = plan.source().workspace();
                            var kind = workspace.channel(cells.source().channel()).kind();
                            var sourceGroups = source != null && source.filter().limited()
                                ? groupQuotas.computeIfAbsent(cells.source(), unused -> new WorldTransferService.GroupQuotas(kind, source.filter()))
                                : null;
                            Map<EndpointRef, WorldTransferService.GroupQuotas> targetGroups = Map.of();
                            var main = new EndpointRef.Me(host.dispatcherId());
                            var placement = cells.targets().get(main);
                            if (placement != null) {
                                var targetPort = workspace.port(placement);
                                if (targetPort.filter().limited()) {
                                    var groups = groupQuotas.computeIfAbsent(placement,
                                        unused -> new WorldTransferService.GroupQuotas(kind, targetPort.filter()));
                                    targetGroups = Map.of(main, groups);
                                }
                                var limit = targetPort.mainInsertLimit();
                                if (limit != null) {
                                    var maximum = mainLimits.computeIfAbsent(placement, unused -> new WorldTransferService.TransferQuota(limit));
                                    if (maximum.exhausted() && cells.targets().size() == 1) continue;
                                    targetQuotas = Map.of(main, maximum);
                                }
                            }
                            groupLimits = new WorldTransferService.GroupLimits(sourceGroups, targetGroups);
                        }
                        // Allow the existing five-second device poll to see brief pulse feedback.
                        long expiresAt = now + Math.max(120, 2L * ready.rule().intervalTicks());
                        Consumer<WorldTransferService.PortObservation> feedback = cells == null ? null
                            : observation -> observe(cells, observation, now, expiresAt);
                        TransferReceipt actual;
                        if(rotated.equals(original)) {
                            var single=new RuleScheduler.ReadyRule(ready.plan(),ready.rule(),ready.snapshot(),List.of(transfer));
                            var result=transfers.execute(single,frame.context(),transferBudget,feedback,quota,targetQuotas,groupLimits);
                            if(result.isEmpty()){redstone.revokeRule(ready.rule().id());diagnostic("MISSING_READY_RECEIPT",ready.rule().id());break;}
                            actual=result.getFirst();
                        } else actual=transfers.transferSingle(ready.rule().id(),rotatedReady,ready.snapshot(),frame.context(),transferBudget,feedback);
                        record(List.of(actual));
                        if (cells != null && route == null && ready.rule().trigger() == Program.Trigger.LEVEL
                            && actual.extracted() == 0 && actual.errorCode().equals("BUDGET_EXHAUSTED"))
                            scheduler.retryLevelTransfer(ready.rule().id(), now);
                        if(!actual.errorCode().isEmpty()){
                            diagnostic(actual.errorCode(),ready.rule().id());
                            redstone.revokeRule(ready.rule().id());break;
                        }
                    }else if(action instanceof RuleScheduler.ReadyRedstone signal){
                        if(!redstone.setLease(signal.action().endpoint(),ready.rule().id(),signal.level(),ready.redstoneLeaseUntilTick(signal.action()),frame.context(),budget)){
                            redstone.revokeRule(ready.rule().id());diagnostic("REDSTONE_GATE_OR_BUDGET_REJECTED",ready.rule().id());break;
                        }
                    }
                }
            }
            // Every actual native signal sample consumes this same wake's remaining local/world call budget.
            if(host.runtimeGate()&&host.programs().revision()==frame.context().programRevision())
                redstone.stageInputs(redstoneReads,frame.context(),budget);
        }catch(RuntimeException ex){suspend();diagnostic("RUNTIME_ERROR:"+ex.getClass().getSimpleName(),null);}
    }
    public void watchdog(){
        if(closed)return;
        if(!host.runtimeGate())suspend();
        else if(lastWake!=level.getGameTime())redstone.clear();
        redstone.watchdog();
    }
    private static List<Program.Read> redstoneReads(Program program,List<Program.Rule> rules){
        var pending=new ArrayDeque<Program.Expression>();
        for(var variable:program.variables())pending.add(variable.definition());
        for(var rule:rules){
            pending.add(rule.condition());
            for(var action:rule.actions()){
                if(action instanceof Program.Transfer transfer){pending.add(transfer.amountPerRun());pending.add(transfer.retainAtSource());}
                else if(action instanceof Program.SetRedstone signal)pending.add(signal.level());
            }
        }
        var reads=new ArrayList<Program.Read>();int visited=0;
        while(!pending.isEmpty()&&++visited<=8192){
            var expression=pending.removeLast();
            if(expression instanceof Program.Read read&&WorldRedstoneAccess.isRedstoneRead(read))reads.add(read);
            else if(expression instanceof Program.Operation operation)pending.addAll(operation.arguments());
        }
        return List.copyOf(reads);
    }
    private static List<EndpointRef> rotate(List<EndpointRef> refs,int cursor){
        var sorted=new ArrayList<>(refs);sorted.sort(Comparator.comparing(ref->ref instanceof EndpointRef.Me me?me.dispatcherId().toString():((EndpointRef.Interface)ref).endpointId().toString()));
        if(sorted.size()>1)Collections.rotate(sorted,-Math.floorMod(cursor,sorted.size()));return List.copyOf(sorted);
    }
    public static Set<EndpointRef> references(Program program){
        return references(program,program.rules());
    }
    private static Set<EndpointRef> references(Program program,List<Program.Rule> rules){
        var refs=new LinkedHashSet<EndpointRef>();for(var variable:program.variables())expressionRefs(variable.definition(),refs);
        for(var rule:rules){expressionRefs(rule.condition(),refs);refs.addAll(actionRefs(rule));}return Set.copyOf(refs);
    }
    private static Set<EndpointRef> actionRefs(Program.Rule rule){
        var refs=new LinkedHashSet<EndpointRef>();
        for(var action:rule.actions()){
            if(action instanceof Program.Transfer transfer){refs.addAll(transfer.sources());refs.addAll(transfer.targets());expressionRefs(transfer.amountPerRun(),refs);expressionRefs(transfer.retainAtSource(),refs);}
            else if(action instanceof Program.SetRedstone signal){refs.add(signal.endpoint());expressionRefs(signal.level(),refs);}
        }return refs;
    }
    private static void expressionRefs(Program.Expression expression,Set<EndpointRef> refs){
        var pending=new ArrayDeque<Program.Expression>();pending.add(expression);int visited=0;
        while(!pending.isEmpty()&&++visited<=8192){
            var value=pending.removeLast();if(value instanceof Program.Read read)refs.add(read.endpoint());
            else if(value instanceof Program.Literal literal&&literal.value() instanceof EndpointRef ref)refs.add(ref);
            else if(value instanceof Program.Operation operation)pending.addAll(operation.arguments());
        }
    }
    @Override public void close(){if(closed)return;closed=true;suspend();redstone.watchdog();WorldRuntimeQueue.unregister(level,this);transfers.close();}
}
