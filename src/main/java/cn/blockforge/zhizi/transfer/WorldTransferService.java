package cn.blockforge.zhizi.transfer;

import appeng.api.networking.IGrid;
import cn.blockforge.zhizi.access.*;
import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.blockentity.*;
import cn.blockforge.zhizi.logic.*;
import cn.blockforge.zhizi.management.AccessPolicy;
import cn.blockforge.zhizi.membership.*;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Real world single-action service. C5 reuses this per dispatcher and owns all cycle/lease scheduling. */
public final class WorldTransferService implements TransferService,AutoCloseable {
    private final ServerLevel level;private final DispatcherBlockEntity host;private final LongSupplier programRevision;
    private final WorldClaimService claims;private final ZhiziMembershipSavedData membership;
    private final RecoverySavedData saved;private final WorldCapabilityAccess capabilities;
    private final Map<UUID,IGrid> meSourceGrids=new HashMap<>();
    private record Attempt(long revision,UUID rule,UUID action) { }
    private final Map<UUID, Integer> targetContinuations = new HashMap<>();
    private long continuationRevision = Long.MIN_VALUE;
    private final Map<Attempt,TransferReceipt> attempts=new HashMap<>();private long attemptsTick=Long.MIN_VALUE;private int recoveryCursor;
    public record Frame(Evaluator.Snapshot snapshot,Context context) { }
    public record PortObservation(EndpointRef endpoint, DispatchWorkspace.IoMode mode, boolean accepted) { }
    public static final class TransferQuota {
        private long remaining;

        public TransferQuota(long amount) { remaining = amount; }
        public boolean exhausted() { return remaining == 0; }
    }
    public static final class GroupQuotas {
        private final FilterMatcher matcher;
        private final TransferQuota[] limits;

        public GroupQuotas(DispatchWorkspace.ChannelKind kind, ResourceFilter filter) {
            matcher = new FilterMatcher(WorldTransferService.kind(kind.type()), filter);
            limits = new TransferQuota[filter.groups().size()];
            for (int i = 0; i < limits.length; i++) {
                Long maximum = filter.groups().get(i).maximum();
                if (maximum != null) limits[i] = new TransferQuota(maximum);
            }
        }

        private TransferQuota quota(ResourcePort.Key key) {
            int index = matcher.firstMatchingGroup(key);
            return index < 0 || index >= limits.length ? null : limits[index];
        }
    }

    public record GroupLimits(GroupQuotas source, Map<EndpointRef, GroupQuotas> targets) {
        private static final GroupLimits NONE = new GroupLimits(null, Map.of());
    }
    public WorldTransferService(ServerLevel level,DispatcherBlockEntity host,LongSupplier programRevision) {
        this.level=level;this.host=host;this.programRevision=Objects.requireNonNull(programRevision);
        thread();claims=new WorldClaimService(level);membership=ZhiziMembershipSavedData.get(level);saved=RecoverySavedData.get(level);capabilities=new WorldCapabilityAccess(level,host);
    }
    private void thread(){if(!level.getServer().isSameThread())throw new IllegalStateException("SERVER_THREAD_REQUIRED");}
    /** Capture only referenced endpoints; no whole-network/world scan and no chunk tickets. */
    public Frame frame(UUID actor,Collection<EndpointRef> references) {
        thread();var instances=new HashMap<UUID,UUID>();var modes=new HashMap<UUID,Long>();var policies=new HashMap<UUID,Long>();
        for(var ref:references)if(ref instanceof EndpointRef.Interface endpoint&&claims.loaded(endpoint.endpointId()) instanceof LogicEndpoint be) {
            instances.put(endpoint.endpointId(),be.instanceId());modes.put(endpoint.endpointId(),be.modeRevision());policies.put(endpoint.endpointId(),be.resourceGate(host).policyRevision());
        }
        long revision=membership.writable()?membership.core().revision(host.dispatcherId()):-1;
        var proof=host.networkGate();long current=programRevision.getAsLong();
        var context=new Context(host.dispatcherId(),host.instanceId(),actor,current,revision,host.primaryEpoch(),host.secondaryEpoch(),proof.policyRevision(),level.getGameTime(),instances,modes,policies);
        var snapshot=new Evaluator.Snapshot(context.gameTime(),current,revision,context.primaryEpoch(),context.secondaryEpoch(),context.policyRevision(),Map.of(),instances,modes);
        return new Frame(snapshot,context);
    }
    private boolean base(Context c) {
        thread();if(!saved.writable()||!membership.writable()||c.actor()==null||!host.dispatcherId().equals(c.dispatcherId())||!host.instanceId().equals(c.dispatcherInstance())
            ||claims.loaded(host.dispatcherId())!=host||host.isRemoved()||!host.runtimeGate()||!host.primaryActive()||!host.physicallyConnected(NodeRole.PRIMARY)
            ||host.node(NodeRole.PRIMARY)==null||!host.node(NodeRole.PRIMARY).hasGridBooted()||host.primaryGrid().isEmpty()
            ||host.primaryGrid().orElse(null)==host.secondaryGrid().orElse(null)
            ||c.gameTime()!=level.getGameTime()||c.programRevision()!=programRevision.getAsLong()
            ||c.membershipRevision()!=membership.core().revision(host.dispatcherId())||c.primaryEpoch()!=host.primaryEpoch()||c.secondaryEpoch()!=host.secondaryEpoch()
            ||c.policyRevision()!=host.networkGate().policyRevision())return false;
        return membership.access().allowed(c.actor(),host.instanceId(),AccessPolicy.Permission.EDIT);
    }
    private boolean endpoint(EndpointRef ref,Context c) {
        if(!base(c))return false;
        if (ref instanceof EndpointRef.Me me) return me.dispatcherId().equals(host.dispatcherId());
        var id=((EndpointRef.Interface)ref).endpointId();
        if(!(claims.loaded(id) instanceof LogicEndpoint be)||!Objects.equals(c.endpointInstances().get(id),be.instanceId())
            ||!Objects.equals(c.endpointModeRevisions().get(id),be.modeRevision())||!membership.access().allowed(c.actor(),be.instanceId(),AccessPolicy.Permission.EDIT))return false;
        var record=membership.core().record(id).orElse(null);if(record==null||!host.dispatcherId().equals(record.claim()))return false;
        var proof=be.resourceGate(host);
        return proof.permitsExecution()&&Objects.equals(c.endpointPolicyRevisions().get(id),proof.policyRevision())&&level.isLoaded(be.targetPosition());
    }
    private static boolean same(Evaluator.Snapshot s,Context c) {
        return s.gameTime()==c.gameTime()&&s.programRevision()==c.programRevision()&&s.membershipRevision()==c.membershipRevision()
            &&s.primaryEpoch()==c.primaryEpoch()&&s.secondaryEpoch()==c.secondaryEpoch()&&s.policyRevision()==c.policyRevision()
            &&s.endpointInstances().equals(c.endpointInstances())&&s.endpointModeRevisions().equals(c.endpointModeRevisions());
    }
    private static ResourcePort.Kind kind(ValueType t) {
        return switch(t){case ITEM_AMOUNT,ITEM_KEY->ResourcePort.Kind.ITEM;case FLUID_AMOUNT_MB,FLUID_KEY->ResourcePort.Kind.FLUID;case FE_AMOUNT->ResourcePort.Kind.FE;case SOURCE_AMOUNT->ResourcePort.Kind.SOURCE;case MANA_AMOUNT->ResourcePort.Kind.MANA;case CHEMICAL_AMOUNT,CHEMICAL_KEY->ResourcePort.Kind.CHEMICAL;default->throw new IllegalArgumentException("UNSUPPORTED_RESOURCE");};
    }
    private static boolean supportsMainStorage(ResourcePort.Kind kind) {
        var magic = ResourceKeys.Magic.forKind(kind);
        return kind == ResourcePort.Kind.ITEM || kind == ResourcePort.Kind.FLUID || kind == ResourcePort.Kind.CHEMICAL
            || magic != null && cn.blockforge.zhizi.compat.magic.MagicMeKeys.available(magic);
    }
    private static UUID id(EndpointRef ref){return ref instanceof EndpointRef.Me me?me.dispatcherId():((EndpointRef.Interface)ref).endpointId();}
    private BlockPos position(EndpointRef ref) {return ref instanceof EndpointRef.Me?host.getBlockPos():((LogicEndpoint)claims.loaded(id(ref))).targetPosition();}
    private TargetArbiter.Target target(EndpointRef ref,ResourcePort.Kind kind){var p=position(ref);return new TargetArbiter.Target(level.dimension().identifier().toString(),p.getX(),p.getY(),p.getZ(),kind);}
    private ResourcePort<ResourcePort.Key> port(EndpointRef ref,ResourcePort.Kind kind,int first,int last,ResourcePort.Key required,BooleanSupplier gate) {
        if(ref instanceof EndpointRef.Me)return new PrimaryMeStoragePort(host,kind,required==null?Set.of():Set.of(required),gate);
        return capabilities.port((EndpointRef.Interface)ref,kind,first,last,gate);
    }
    private TransferReceipt failure(UUID rule,UUID action,Context c,String error) {
        return new TransferReceipt(UUID.randomUUID(),rule,action,host.dispatcherId(),host.dispatcherId(),ResourceKeys.Energy.FE,0,0,0,0,0,level.getGameTime(),c.programRevision(),c.membershipRevision(),c.primaryEpoch(),error);
    }
    /** B's all-program entry is explicitly rejected; only C3 ReadyRule/ReadyTransfer can reach effects. */
    @Override @Deprecated public TransferReceipt execute(ProgramValidator.CompiledPlan plan,Context c){return failure(new UUID(0,0),new UUID(0,0),c,"READY_ACTION_REQUIRED");}
    @Override public List<TransferReceipt> execute(RuleScheduler.ReadyRule ready,Context c,Evaluator.Budget budget) {
        return execute(ready, c, budget, null);
    }

    public List<TransferReceipt> execute(RuleScheduler.ReadyRule ready, Context c, Evaluator.Budget budget,
            Consumer<PortObservation> feedback) {
        return execute(ready, c, budget, feedback, null);
    }

    public List<TransferReceipt> execute(RuleScheduler.ReadyRule ready, Context c, Evaluator.Budget budget,
            Consumer<PortObservation> feedback, TransferQuota quota) {
        return execute(ready, c, budget, feedback, quota, Map.of());
    }

    public List<TransferReceipt> execute(RuleScheduler.ReadyRule ready, Context c, Evaluator.Budget budget,
            Consumer<PortObservation> feedback, TransferQuota quota, Map<EndpointRef, TransferQuota> targetQuotas) {
        return execute(ready, c, budget, feedback, quota, targetQuotas, GroupLimits.NONE);
    }

    public List<TransferReceipt> execute(RuleScheduler.ReadyRule ready, Context c, Evaluator.Budget budget,
            Consumer<PortObservation> feedback, TransferQuota quota, Map<EndpointRef, TransferQuota> targetQuotas,
            GroupLimits groupLimits) {
        thread();var receipts=new ArrayList<TransferReceipt>();
        if(!ready.plan().source().enabled()||!ready.rule().enabled()||!ready.plan().orderedRules().contains(ready.rule())
            ||!host.dispatcherId().equals(ready.plan().dispatcherId())||ready.plan().source().revision()!=c.programRevision()||!same(ready.snapshot(),c))return List.of(failure(ready.rule().id(),new UUID(0,0),c,"STALE"));
        // Preflight the whole ready rule before its first effect, including redstone references owned by C5.
        for(var action:ready.actions()) {
            if(action instanceof RuleScheduler.ReadyTransfer transfer) {
                if(!ready.rule().actions().contains(transfer.action()))return List.of(failure(ready.rule().id(),transfer.id(),c,"UNCOMPILED_ACTION"));
                var refs = new ArrayList<>(transfer.action().sources());
                if (!ready.plan().transferCells().containsKey(transfer.id())) refs.addAll(transfer.action().targets());
                for(var ref:refs)if(!endpoint(ref,c))return List.of(failure(ready.rule().id(),transfer.id(),c,"ENDPOINT_NOT_AVAILABLE_OR_BLOCKED"));
            }else if(action instanceof RuleScheduler.ReadyRedstone redstone&&!endpoint(redstone.action().endpoint(),c))
                return List.of(failure(ready.rule().id(),redstone.id(),c,"ENDPOINT_NOT_AVAILABLE_OR_BLOCKED"));
        }
        for(var action:ready.actions())if(action instanceof RuleScheduler.ReadyTransfer transfer) {
            if(!ready.rule().actions().contains(transfer.action()))return List.of(failure(ready.rule().id(),transfer.id(),c,"UNCOMPILED_ACTION"));
            receipts.add(transferExact(ready.rule().id(), transfer, ready.snapshot(), c, budget, null, feedback,
                ready.plan().transferCells().containsKey(transfer.id()), quota, targetQuotas, groupLimits));
            if(!base(c))break;
        }
        return List.copyOf(receipts);
    }
    @Override public TransferReceipt transferSingle(UUID rule,RuleScheduler.ReadyTransfer ready,Evaluator.Snapshot snapshot,Context c,Evaluator.Budget budget) {
        return transferExact(rule,ready,snapshot,c,budget,null);
    }

    public TransferReceipt transferSingle(UUID rule, RuleScheduler.ReadyTransfer ready, Evaluator.Snapshot snapshot, Context c,
            Evaluator.Budget budget, Consumer<PortObservation> feedback) {
        return transferExact(rule, ready, snapshot, c, budget, null, feedback, false, null, Map.of(), GroupLimits.NONE);
    }
    /** Optional exact native key is server supplied, preserving all components; ID/tag mode keeps each variant separate. */
    public TransferReceipt transferExact(UUID rule,RuleScheduler.ReadyTransfer ready,Evaluator.Snapshot snapshot,Context c,Evaluator.Budget budget,ResourcePort.Key exact) {
        return transferExact(rule, ready, snapshot, c, budget, exact, null, false, null, Map.of(), GroupLimits.NONE);
    }

    private TransferReceipt transferExact(UUID rule, RuleScheduler.ReadyTransfer ready, Evaluator.Snapshot snapshot, Context c,
            Evaluator.Budget budget, ResourcePort.Key exact, Consumer<PortObservation> feedback, boolean independentTargets,
            TransferQuota quota, Map<EndpointRef, TransferQuota> targetQuotas, GroupLimits groupLimits) {
        thread();long now=level.getGameTime();if(now!=attemptsTick){attempts.clear();attemptsTick=now;}
        var attempt=new Attempt(c.programRevision(),rule,ready.id());var old=attempts.get(attempt);if(old!=null)return old;
        if(attempts.size()>=1024)return failure(rule,ready.id(),c,"ATTEMPT_LIMIT");
        // Reserve before provider callbacks to prevent a nested world service call with the same action.
        var busy=failure(rule,ready.id(),c,"BUSY");attempts.put(attempt,busy);
        var result=transferExact0(rule,ready,snapshot,c,budget,exact,feedback,independentTargets,quota,targetQuotas,groupLimits);attempts.put(attempt,result);return result;
    }
    private TransferReceipt transferExact0(UUID rule,RuleScheduler.ReadyTransfer ready,Evaluator.Snapshot snapshot,Context c,Evaluator.Budget budget,
            ResourcePort.Key exact, Consumer<PortObservation> feedback, boolean independentTargets,
            TransferQuota quota, Map<EndpointRef, TransferQuota> targetQuotas, GroupLimits groupLimits) {
        thread();var action=ready.action();
        try {
            if(!same(snapshot,c)||!base(c))return failure(rule,action.id(),c,"STALE_OR_BLOCKED");
            var kind=kind(action.amountType());if(kind==ResourcePort.Kind.CHEMICAL&&!cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available())return failure(rule,action.id(),c,"UNSUPPORTED_CHEMICAL");
            if(ready.amount()<=0||ready.retain()<0)return failure(rule,action.id(),c,"INVALID_AMOUNT");
            if (continuationRevision != c.programRevision()) {
                targetContinuations.clear();
                continuationRevision = c.programRevision();
            }
            var refs = new ArrayList<>(action.sources());
            var targets = action.targets();
            if (!independentTargets) refs.addAll(targets);
            if (targets.isEmpty() || refs.stream().anyMatch(ref -> !endpoint(ref, c)))
                return failure(rule, action.id(), c, "ENDPOINT_NOT_AVAILABLE_OR_BLOCKED");
            if (!supportsMainStorage(kind) && (action.sources().stream().anyMatch(EndpointRef.Me.class::isInstance)
                    || targets.stream().anyMatch(EndpointRef.Me.class::isInstance)))
                return failure(rule, action.id(), c, "UNSUPPORTED_ME_RESOURCE");
            UUID ledgerId=host.ensureResourceLedger();retryPending(budget);
            if(!saved.core().pending(ledgerId).isEmpty())return failure(rule,action.id(),c,"RECOVERY_PENDING");
            var selector=exact!=null?ResourceSelector.exact(exact):action.mark()!=null?ResourceSelector.marked(kind,action.mark())
                : action.selector().isEmpty() && kind != ResourcePort.Kind.FE && ResourceKeys.Magic.forKind(kind) == null ? null : ResourceSelector.parse(kind,action.selector());
            var sourceFilters = new FilterMatcher(kind, action.sourceFilter());
            var targetFilters = new FilterMatcher(kind, action.targetFilter());
            if(exact!=null&&exact.kind()!=kind)return failure(rule,action.id(),c,"KEY_KIND_MISMATCH");
            TransferReceipt delivered = null;
            long remaining = quota == null ? ready.amount() : Math.min(ready.amount(), quota.remaining);
            if (remaining == 0) return failure(rule, action.id(), c, "QUOTA_EXHAUSTED");
            int targetAttempt = 0;
            for(var source:action.sources()) {
                BooleanSupplier readGate=()->endpoint(source,c);
                var sourcePort=port(source,kind,action.firstSlot(),action.lastSlot(),selector == null ? null : selector.exactKey(),readGate);
                if (sourcePort instanceof PrimaryMeStoragePort me) {
                    if (selector != null) me.discover(selector.discoveryKey());
                    sourceFilters.discover(me);
                    targetFilters.discover(me);
                }
                var read=sourcePort.read(128,budget);
                if (read.status()!=ResourcePort.Status.KNOWN) {
                    if (TypedTransferEngine.cannotAccess(read.status()))
                        observe(feedback, source, DispatchWorkspace.IoMode.EXTRACT, TypedTransferEngine.PortResult.REJECTED);
                    return failure(rule,action.id(),c,read.status().name());
                }
                boolean sourceHasStock = false;
                for(var amount:read.amounts())if((selector == null || selector.matches(amount.key()))
                    && sourceFilters.matches(amount.key()) && amount.amount() > ready.retain()) {
                    sourceHasStock = true;
                    if (!targetFilters.matches(amount.key())) continue;
                    var sourceGroup = groupLimits.source() == null ? null : groupLimits.source().quota(amount.key());
                    long requested=Math.min(remaining,Math.subtractExact(amount.amount(),ready.retain()));
                    int start = independentTargets ? targetContinuations.getOrDefault(action.id(), 0) : 0;
                    for (int offset = 0; offset < targets.size(); offset++) {
                        int index = (start + offset) % targets.size();
                        var destination = targets.get(index);
                        var targetQuota = targetQuotas.get(destination);
                        if (targetQuota != null && targetQuota.exhausted()) continue;
                        var targetGroups = groupLimits.targets().get(destination);
                        var targetGroup = targetGroups == null ? null : targetGroups.quota(amount.key());
                        long targetRequest = targetQuota == null ? requested : Math.min(requested, targetQuota.remaining);
                        if (sourceGroup != null) targetRequest = Math.min(targetRequest, sourceGroup.remaining);
                        if (targetGroup != null) targetRequest = Math.min(targetRequest, targetGroup.remaining);
                        if (targetRequest == 0) continue;
                        if (independentTargets && !endpoint(destination, c)) continue;
                        if(source instanceof EndpointRef.Me&&destination instanceof EndpointRef.Me||target(source,kind).equals(target(destination,kind)))continue;
                        BooleanSupplier gate=()->endpoint(source,c)&&endpoint(destination,c);
                        if(!gate.getAsBoolean())return failure(rule,action.id(),c,"STALE_OR_BLOCKED");
                        var targetPort=port(destination,kind,action.firstSlot(),action.lastSlot(),amount.key(),gate);
                        ResourcePort<ResourcePort.Key> actionSource=port(source,kind,action.firstSlot(),action.lastSlot(),amount.key(),gate);
                        if(ready.retain()>0)actionSource=new RetainedResourcePort(actionSource,ready.retain());
                        String targetKey = action.fillTargets() ? ":" + targetAttempt++ : "";
                        UUID op=UUID.nameUUIDFromBytes((host.instanceId()+":"+rule+":"+action.id()+":"+c.programRevision()+":"+c.gameTime()+targetKey).getBytes(java.nio.charset.StandardCharsets.UTF_8));var p=position(source);var sourceBe=source instanceof EndpointRef.Interface?(LogicEndpoint)claims.loaded(id(source)):null;
                        UUID sourceInstance=sourceBe==null?host.instanceId():sourceBe.instanceId();
                        UUID targetInstance=destination instanceof EndpointRef.Me?host.instanceId():c.endpointInstances().get(id(destination));
                        var sourceFace=sourceBe==null?null:sourceBe.machineFace(((EndpointRef.Interface)source).face());
                        var proof=new TransferReceipt.Proof(host.dispatcherId(),host.instanceId(),c.actor(),sourceInstance,targetInstance,sourceBe==null?null:sourceBe.ownerClaim().orElse(null),c.secondaryEpoch(),c.policyRevision(),sourceBe==null?0:sourceBe.modeRevision(),destination instanceof EndpointRef.Me?0:c.endpointModeRevisions().get(id(destination)),sourceBe==null?"ME_PRIMARY":sourceBe.connectionMode().name(),sourceBe==null,level.dimension().identifier().toString(),p.getX(),p.getY(),p.getZ(),sourceFace);
                        var intent=new TransferReceipt(op,rule,action.id(),id(source),id(destination),amount.key(),targetRequest,0,0,0,0,c.gameTime(),c.programRevision(),c.membershipRevision(),c.primaryEpoch(),"",proof);
                        if(sourceBe==null)meSourceGrids.put(op,host.primaryGrid().orElseThrow());
                        var receipt=new TypedTransferEngine(saved.core(),saved.arbiter()).transferSingle(ledgerId,intent,actionSource,targetPort,target(source,kind),target(destination,kind),gate,budget,
                            feedback == null ? null : (from, to) -> {
                                observe(feedback, source, DispatchWorkspace.IoMode.EXTRACT, from);
                                observe(feedback, destination, DispatchWorkspace.IoMode.INSERT, to);
                            });
                        if(receipt.pending()==0)meSourceGrids.remove(op);
                        if (quota != null) quota.remaining -= receipt.delivered();
                        if (targetQuota != null) targetQuota.remaining -= receipt.delivered();
                        if (sourceGroup != null) sourceGroup.remaining -= receipt.delivered();
                        if (targetGroup != null) targetGroup.remaining -= receipt.delivered();
                        if (receipt.pending() > 0 || saved.core().faulted(ledgerId)) return receipt;
                        if (receipt.errorCode().equals("BUDGET_EXHAUSTED")) {
                            // Retry the first unprocessed target on the next cycle with a fresh slice.
                            if (independentTargets) targetContinuations.put(action.id(), index);
                            return delivered == null ? receipt : delivered;
                        }
                        if (receipt.extracted() > 0 && !action.fillTargets()) return receipt;
                        if (receipt.delivered() > 0) {
                            delivered = receipt;
                            remaining -= receipt.delivered();
                            requested -= receipt.delivered();
                            if (remaining <= 0) {
                                targetContinuations.remove(action.id());
                                return receipt;
                            }
                            if (requested <= 0) break;
                        }
                    }
                }
                if (!sourceHasStock)
                    observe(feedback, source, DispatchWorkspace.IoMode.EXTRACT, TypedTransferEngine.PortResult.REJECTED);
            }
            targetContinuations.remove(action.id());
            return delivered == null ? failure(rule,action.id(),c,"NO_AVAILABLE_MATCH_OR_TARGET") : delivered;
        }catch(RuntimeException ex){return failure(rule,action.id(),c,"TRANSFER_ERROR:"+ex.getClass().getSimpleName());}
    }

    private static void observe(Consumer<PortObservation> feedback, EndpointRef endpoint, DispatchWorkspace.IoMode mode,
            TypedTransferEngine.PortResult result) {
        if (feedback != null && result != TypedTransferEngine.PortResult.UNOBSERVED)
            feedback.accept(new PortObservation(endpoint, mode, result == TypedTransferEngine.PortResult.ACCEPTED));
    }
    public record RecoveredDelivery(String code,TransferReceipt receipt) {
        public boolean success(){return "OK".equals(code);}
    }
    /** Owner intent only: fresh CURRENT target, no source extraction/refund or source proof rewrite.
     * Ledger lock + target arbiter cover provider callbacks; persistent action IDs prevent replay. */
    public RecoveredDelivery deliverRecovered(UUID actor,UUID operation,UUID action,long expectedPending,EndpointRef destination,Evaluator.Budget budget) {
        thread();
        if (destination instanceof EndpointRef.Me) return new RecoveredDelivery(PrimaryMeStoragePort.REJECTION_CODE, null);
        if(actor==null||operation==null||action==null||destination==null||budget==null||expectedPending<0
            ||!host.ownerId().filter(actor::equals).isPresent()||!membership.writable()
            ||!membership.access().allowed(actor,host.instanceId(),AccessPolicy.Permission.OWNER))return new RecoveredDelivery("NOT_AUTHORIZED",null);
        var player=level.getServer().getPlayerList().getPlayer(actor);
        if(player==null||!player.isAlive()||player.isSpectator()||player.level()!=level||!saved.writable()
            ||host.resourceLedgerId().isEmpty())return new RecoveredDelivery("UNAVAILABLE",null);
        UUID ledger=host.resourceLedgerId().orElseThrow();
        if(!saved.core().matches(ledger,host.dispatcherId(),host.instanceId())||!actor.equals(saved.core().binding(ledger).owner()))return new RecoveredDelivery("BINDING_MISMATCH",null);
        var original=saved.core().receipt(ledger,operation);
        if(original==null)return new RecoveredDelivery("UNKNOWN_OPERATION",null);
        if(saved.core().faulted(ledger))return new RecoveredDelivery("QUARANTINED",original);
        var audit=cn.blockforge.zhizi.recovery.RecoveryDeliverySavedData.get(level);
        if(!audit.writable())return new RecoveredDelivery("AUDIT_DISABLED",original);
        if(audit.seen(action))return new RecoveredDelivery("DUPLICATE_ACTION",original);
        if(original.pending()!=expectedPending)return new RecoveredDelivery("REVISION_CONFLICT",original);
        if(original.pending()==0)return new RecoveredDelivery("NO_PENDING",original);
        var kind=original.key().kind();
        if(kind==ResourcePort.Kind.REDSTONE
            ||kind==ResourcePort.Kind.CHEMICAL&&!cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available()
            ||destination instanceof EndpointRef.Me&&!supportsMainStorage(kind))
            return new RecoveredDelivery("UNSUPPORTED_RESOURCE",original);
        var current=frame(actor,List.of(destination)).context();
        BooleanSupplier gate=()->player.isAlive()&&!player.isSpectator()&&player.level()==level
            &&player.containerMenu instanceof cn.blockforge.zhizi.menu.DispatcherManagementMenu menu
            &&menu.serverService()!=null&&menu.serverService().recoveryOwnerAuthorized(host.dispatcherId())
            &&host.runtimeGate()&&host.ownerId().filter(actor::equals).isPresent()
            &&membership.access().allowed(actor,host.instanceId(),AccessPolicy.Permission.OWNER)
            &&saved.core().matches(ledger,host.dispatcherId(),host.instanceId())&&!saved.core().faulted(ledger)&&endpoint(destination,current);
        if(!gate.getAsBoolean())return new RecoveredDelivery("TARGET_NOT_AUTHORIZED",original);
        if(!saved.core().enter(ledger))return new RecoveredDelivery("BUSY",original);
        boolean started=false;
        try {
            var r=saved.core().receipt(ledger,operation);
            if(r.pending()!=expectedPending)return new RecoveredDelivery("REVISION_CONFLICT",r);
            if(!budget.consumeStep()||!gate.getAsBoolean())return new RecoveredDelivery("BLOCKED",r);
            var buffer=new TargetArbiter.Target("recovery:"+ledger,0,0,0,kind);
            var lock=saved.arbiter().acquire(buffer,target(destination,kind));
            if(lock.isEmpty())return new RecoveredDelivery("TARGET_BUSY",r);
            try(var lease=lock.get()) {
                if(!audit.begin(action,actor,ledger,operation,id(destination),destination instanceof EndpointRef.Me,level.getGameTime(),r.pending()))
                    return new RecoveredDelivery("ACTION_LIMIT_OR_DUPLICATE",r);
                started=true;
                var receiver=port(destination,kind,0,-1,r.key(),gate);
                var simulated=receiver.simulateInsert(r.key(),r.pending(),budget);
                if(!recoveryReceipt(simulated,r.key(),r.pending())) {
                    if(simulated!=null&&simulated.actual()==0&&simulated.status()!=ResourcePort.Status.KNOWN
                        &&simulated.status()!=ResourcePort.Status.PROVIDER_VIOLATION
                        &&simulated.unexpectedReturn()!=null&&simulated.unexpectedReturn().isEmpty()) {
                        audit.finish(action,0,"TARGET_BLOCKED");return new RecoveredDelivery("TARGET_BLOCKED",r);
                    }
                    saved.core().fault(ledger,"RETARGET_SIMULATION_INVALID");audit.finish(action,0,"QUARANTINED");return new RecoveredDelivery("QUARANTINED",r);
                }
                if(simulated.actual()==0||!gate.getAsBoolean()) {
                    audit.finish(action,0,"TARGET_BLOCKED");return new RecoveredDelivery("TARGET_BLOCKED",r);
                }
                var accepted=receiver.insert(r.key(),simulated.actual(),budget);
                if(!recoveryReceipt(accepted,r.key(),simulated.actual())) {
                    if(accepted!=null&&accepted.actual()==0&&accepted.status()!=ResourcePort.Status.KNOWN
                        &&accepted.status()!=ResourcePort.Status.PROVIDER_VIOLATION) {
                        audit.finish(action,0,"TARGET_BLOCKED");return new RecoveredDelivery("TARGET_BLOCKED",r);
                    }
                    if(accepted!=null&&accepted.unexpectedReturn()!=null&&accepted.unexpectedReturn().isPresent()) {
                        var obligation=accepted.unexpectedReturn().orElseThrow();
                        saved.core().obligation(ledger,operation,obligation.key(),obligation.amount(),"RETARGET_UNEXPECTED_RETURN");
                    }
                    saved.core().fault(ledger,"RETARGET_RECEIPT_UNCERTAIN");audit.finish(action,0,"QUARANTINED");return new RecoveredDelivery("QUARANTINED",r);
                }
                // Book the true receipt before any later proof check. Provider gate revocation
                // during a legal partial insert cannot erase an already accepted obligation.
                long actual=accepted.actual();
                if(actual>0) {
                    var next=r.amounts(r.key(),r.extracted(),Math.addExact(r.delivered(),actual),r.returned(),"RETARGET:"+id(destination));
                    saved.core().update(ledger,next);r=next;
                }
                audit.finish(action,actual,actual>0?"DELIVERED":"TARGET_FULL");
                return new RecoveredDelivery(actual>0?"OK":"TARGET_FULL",r);
            }
        }catch(RuntimeException invalid) {
            saved.core().fault(ledger,"RETARGET_EXCEPTION_UNCERTAIN");
            if(started)audit.finish(action,0,"UNCERTAIN");
            return new RecoveredDelivery("QUARANTINED",saved.core().receipt(ledger,operation));
        }finally {saved.core().leave(ledger);}
    }
    private static boolean recoveryReceipt(ResourcePort.Result<?> receipt,ResourcePort.Key key,long offered) {
        return receipt!=null&&receipt.status()==ResourcePort.Status.KNOWN&&receipt.actual()>=0&&receipt.actual()<=offered
            &&receipt.actualKey()!=null&&(receipt.actual()==0||key.equals(receipt.actualKey().orElse(null)))
            &&receipt.unexpectedReturn()!=null&&receipt.unexpectedReturn().isEmpty();
    }
    /** Recovery is source-only, uses current authority and never extracts. Old epochs/modes do not grant trust. */
    public List<TransferReceipt> retryPending(Evaluator.Budget budget) {
        thread();if(!saved.writable()||host.resourceLedgerId().isEmpty())return List.of();UUID ledger=host.resourceLedgerId().orElseThrow();
        if(!saved.core().matches(ledger,host.dispatcherId(),host.instanceId()))return List.of();var results=new ArrayList<TransferReceipt>();
        var balances=saved.core().pending(ledger);int count=Math.min(8,balances.size());int start=balances.isEmpty()?0:Math.floorMod(recoveryCursor,balances.size());
        recoveryCursor=balances.isEmpty()?0:(start+count)%balances.size();
        for(int i=0;i<count;i++) {
            if(!budget.consumeStep())break;var balance=balances.get((start+i)%balances.size());
            var receipt=saved.core().receipt(ledger,balance.opId());var proof=receipt.proof();if(proof==null||!host.instanceId().equals(proof.dispatcherInstance())||!host.dispatcherId().equals(proof.dispatcherId())||proof.owner()==null)continue;
            EndpointRef source=proof.sourceMe()?new EndpointRef.Me(host.dispatcherId()):new EndpointRef.Interface(receipt.sourceEndpoint());
            var current=frame(proof.owner(),List.of(source)).context();
            BooleanSupplier gate=()->{
                if(!endpoint(source,current)||!proof.dimension().equals(level.dimension().identifier().toString()))return false;
                if(proof.sourceMe())return meSourceGrids.get(receipt.opId())==host.primaryGrid().orElse(null);
                var be=claims.loaded(receipt.sourceEndpoint());return be instanceof LogicEndpoint endpoint&&endpoint.instanceId().equals(proof.sourceInstance())
                    &&Objects.equals(endpoint.ownerClaim().orElse(null),proof.sourceClaim())&&endpoint.targetPosition().equals(new BlockPos(proof.sourceX(),proof.sourceY(),proof.sourceZ()));
            };
            if(!gate.getAsBoolean())continue;
            var sourcePort=proof.sourceMe()?port(source,receipt.key().kind(),0,-1,receipt.key(),gate)
                :capabilities.refundPort(receipt.sourceEndpoint(),receipt.key().kind(),proof.sourceFace(),gate);
            var result=new TypedTransferEngine(saved.core(),saved.arbiter()).retryPending(ledger,receipt.opId(),sourcePort,gate,level.getGameTime(),budget);results.add(result);if(result.pending()==0)meSourceGrids.remove(receipt.opId());
        }return List.copyOf(results);
    }
    /** C3 has already charged one entry call. Forward every further real call/scan to its shared wrapper. */
    private static final class Prepaid implements Evaluator.Budget {
        private final Evaluator.Budget delegate;private boolean first=true;Prepaid(Evaluator.Budget delegate){this.delegate=delegate;}
        public boolean consumeStep(){return delegate.consumeStep();}
        public boolean consumeScannedSlot(){return delegate.consumeScannedSlot();}
        public boolean consumeCapability(){if(first){first=false;return true;}return delegate.consumeCapability();}
    }
    public void useLogicItems(EndpointRef source, ResourceFilter filter, Context context, Evaluator.Budget budget,
            long count, java.util.function.UnaryOperator<net.minecraft.world.item.ItemStack> action) {
        if (filter.empty() || !endpoint(source, context)) return;
        var selectors = selectors(ResourcePort.Kind.ITEM, filter);
        var sourcePort = port(source, ResourcePort.Kind.ITEM, -1, -1, null, () -> endpoint(source, context));
        var stored = sourcePort.read(128, budget);
        if (stored.status() != ResourcePort.Status.KNOWN) return;
        for (var entry : stored.amounts()) {
            if (!(entry.key() instanceof ResourceKeys.Item item) || !matching(selectors, item)) continue;
            long available = entry.amount();
            while (available > 0 && count > 0) {
                long batch = Math.min(Math.min(count, available), item.maxStackSize());
                var extracted = sourcePort.extract(item, batch, budget);
                if (extracted.status() != ResourcePort.Status.KNOWN || extracted.actual() == 0) break;
                available -= extracted.actual();
                long unused = extracted.actual();
                boolean rejected = false;
                try {
                    while (unused > 0 && budget.consumeStep()) {
                        unused--;
                        var remainder = action.apply(item.nativeKey().toStack(1));
                        if (!remainder.isEmpty()) {
                            returnLogicStack(source, sourcePort, remainder, budget);
                            if (item.equals(new ResourceKeys.Item(appeng.api.stacks.AEItemKey.of(remainder)))) {
                                rejected = true;
                                break;
                            }
                        }
                        count--;
                    }
                } finally {
                    if (unused > 0) returnLogicStack(source, sourcePort, item.nativeKey().toStack((int) unused), budget);
                }
                if (count == 0 || unused > 0 && !rejected) return;
                if (rejected) break;
            }
        }
    }

    private void returnLogicStack(EndpointRef source, ResourcePort<ResourcePort.Key> sourcePort,
            net.minecraft.world.item.ItemStack stack, Evaluator.Budget budget) {
        var key = new ResourceKeys.Item(appeng.api.stacks.AEItemKey.of(stack));
        var returned = sourcePort.insert(key, stack.getCount(), budget);
        if (returned.actual() >= stack.getCount()) return;
        var pos = position(source);
        net.minecraft.world.Containers.dropItemStack(level, pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5,
            stack.copyWithCount(stack.getCount() - (int) returned.actual()));
    }

    public boolean useLogicFluid(EndpointRef source, ResourceFilter filter, Context context, Evaluator.Budget budget,
            Predicate<ResourceKeys.Fluid> canPlace, Predicate<ResourceKeys.Fluid> place) {
        if (filter.empty() || !endpoint(source, context)) return false;
        var selectors = selectors(ResourcePort.Kind.FLUID, filter);
        var sourcePort = port(source, ResourcePort.Kind.FLUID, -1, -1, null, () -> endpoint(source, context));
        var stored = sourcePort.read(128, budget);
        if (stored.status() != ResourcePort.Status.KNOWN) return false;
        for (var entry : stored.amounts()) {
            if (!(entry.key() instanceof ResourceKeys.Fluid fluid) || entry.amount() < 1000
                || !matching(selectors, fluid) || !canPlace.test(fluid)) continue;
            if (sourcePort.simulateExtract(fluid, 1000, budget).actual() < 1000) continue;
            long now = level.getGameTime();
            UUID ledger = host.ensureResourceLedger();
            UUID operation = UUID.randomUUID();
            if (!saved.core().pending(ledger).isEmpty() || !saved.core().reserve(ledger, operation, fluid, 1000)) return false;
            var extracted = sourcePort.extract(fluid, 1000, budget);
            if (extracted.actual() <= 0) {
                saved.core().releaseReservation(ledger, operation);
                continue;
            }
            var pos = position(source);
            var endpoint = source instanceof EndpointRef.Interface ref ? (LogicEndpoint) claims.loaded(ref.endpointId()) : null;
            var proof = new TransferReceipt.Proof(host.dispatcherId(), host.instanceId(), context.actor(),
                endpoint == null ? host.instanceId() : endpoint.instanceId(), host.instanceId(),
                endpoint == null ? null : endpoint.ownerClaim().orElse(null), context.secondaryEpoch(), context.policyRevision(),
                endpoint == null ? 0 : endpoint.modeRevision(), 0, endpoint == null ? "ME_PRIMARY" : endpoint.connectionMode().name(),
                endpoint == null, level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ(),
                endpoint == null ? null : endpoint.machineFace(((EndpointRef.Interface) source).face()));
            if (source instanceof EndpointRef.Me) meSourceGrids.put(operation, host.primaryGrid().orElseThrow());
            var receipt = new TransferReceipt(operation, operation, operation, id(source), host.dispatcherId(), fluid,
                1000, extracted.actual(), 0, 0, extracted.actual(), now, context.programRevision(), context.membershipRevision(),
                context.primaryEpoch(), "WORLD_FLUID_PLACEMENT", proof);
            saved.core().recordExtracted(ledger, receipt);
            if (extracted.actual() == 1000 && place.test(fluid)) {
                saved.core().update(ledger, receipt.amounts(fluid, 1000, 1000, 0, "OK"));
                meSourceGrids.remove(operation);
                return true;
            }
            var returned = sourcePort.insert(fluid, extracted.actual(), budget);
            saved.core().update(ledger, receipt.amounts(fluid, extracted.actual(), 0, returned.actual(), "WORLD_FLUID_REJECTED"));
            if (returned.actual() == extracted.actual()) meSourceGrids.remove(operation);
            return false;
        }
        return false;
    }

    public OptionalLong readMainEnergy(EndpointRef ref, boolean active, Context context, Evaluator.Budget budget) {
        if (!(ref instanceof EndpointRef.Me) || !endpoint(ref, context) || !budget.consumeCapability())
            return OptionalLong.empty();
        var grid = host.primaryGrid().orElseThrow();
        if (active) return OptionalLong.of(grid.getEnergyService().isNetworkPowered() ? 1 : 0);
        return OptionalLong.of((long) appeng.api.config.PowerUnit.AE.convertTo(appeng.api.config.PowerUnit.FE,
            grid.getEnergyService().getStoredPower()));
    }

    private static final class FilterMatcher {
        private record Choice(int index, List<ResourceSelector> included, ResourceSelector excluded) {
            boolean matches(ResourcePort.Key key) {
                return matching(included, key) && (excluded == null || !excluded.matches(key));
            }
        }
        private final List<Choice> choices = new ArrayList<>();
        private final List<ResourceSelector> excluded = new ArrayList<>();

        FilterMatcher(ResourcePort.Kind kind, ResourceFilter filter) {
            for (int index = 0; index < filter.groups().size(); index++) {
                var group = filter.groups().get(index);
                if (group.empty()) continue;
                var matches = new ArrayList<ResourceSelector>();
                if (group.mark() != null) matches.add(ResourceSelector.marked(kind, group.mark()));
                var selector = group.selector();
                if (!selector.isEmpty()) matches.add(selector.startsWith("#")
                    ? ResourceSelector.tag(kind, net.minecraft.resources.Identifier.parse(selector.substring(1)))
                    : ResourceSelector.parse(kind, selector));
                var deny = group.excludedTag().isEmpty() ? null
                    : ResourceSelector.tag(kind, net.minecraft.resources.Identifier.parse(group.excludedTag()));
                if (!matches.isEmpty()) choices.add(new Choice(index, matches, deny));
                else if (deny != null) excluded.add(deny);
            }
            for (var id : filter.legacyIds()) choices.add(new Choice(-1, List.of(ResourceSelector.parse(kind, id)), null));
        }

        boolean matches(ResourcePort.Key key) {
            return excluded.stream().noneMatch(selector -> selector.matches(key))
                && (choices.isEmpty() || choices.stream().anyMatch(choice -> choice.matches(key)));
        }

        int firstMatchingGroup(ResourcePort.Key key) {
            for (var choice : choices) if (choice.matches(key)) return choice.index();
            return -1;
        }

        void discover(PrimaryMeStoragePort port) {
            for (var choice : choices) for (var selector : choice.included()) port.discover(selector.discoveryKey());
        }
    }

    private static List<ResourceSelector> selectors(ResourcePort.Kind kind, ResourceFilter filter) {
        var selectors = new ArrayList<ResourceSelector>();
        for (var mark : filter.marks()) selectors.add(ResourceSelector.marked(kind, mark));
        for (var tag : filter.tags()) selectors.add(ResourceSelector.tag(kind, net.minecraft.resources.Identifier.parse(tag)));
        for (var id : filter.ids()) selectors.add(ResourceSelector.parse(kind, id));
        return selectors;
    }

    private static boolean matching(List<ResourceSelector> filters, ResourcePort.Key key) {
        return filters.isEmpty() || filters.stream().anyMatch(filter -> filter.matches(key));
    }

    public java.util.OptionalLong readLogicAmount(EndpointRef ref, ValueType type, List<ResourceMark> marks,
            List<String> tags, Context context, Evaluator.Budget budget) {
        if (!endpoint(ref, context)) return java.util.OptionalLong.empty();
        var kind = kind(type);
        var selectors = new ArrayList<ResourceSelector>();
        for (var mark : marks) selectors.add(ResourceSelector.marked(kind, mark));
        for (var tag : tags) selectors.add(ResourceSelector.tag(kind, net.minecraft.resources.Identifier.parse(tag)));
        try {
            var resourcePort = port(ref, kind, -1, -1, null, () -> endpoint(ref, context));
            var amounts = resourcePort.read(128, budget);
            if (amounts.status() != ResourcePort.Status.KNOWN) return java.util.OptionalLong.empty();
            long count = 0;
            for (var amount : amounts.amounts()) {
                if (selectors.isEmpty() || selectors.stream().anyMatch(selector -> selector.matches(amount.key())))
                    count = Math.addExact(count, amount.amount());
            }
            return java.util.OptionalLong.of(count);
        } catch (RuntimeException invalid) {
            return java.util.OptionalLong.empty();
        }
    }

    public EvalResult<?> read(Program.Read read,Evaluator.Snapshot snapshot,Context context,Evaluator.Budget budget) {
        thread();
        if(!same(snapshot,context)||!endpoint(read.endpoint(),context))return new EvalResult.Unavailable<>("ENDPOINT_NOT_AVAILABLE_OR_BLOCKED");
        if(read.selector().equals("processing"))return new EvalResult.Unavailable<>("UNKNOWN_NO_PROCESSING_ADAPTER");
        try {
            var kind=kind(read.type());if(kind==ResourcePort.Kind.CHEMICAL&&!cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available())return new EvalResult.Unavailable<>("UNSUPPORTED_CHEMICAL");
            if(read.endpoint() instanceof EndpointRef.Me&&!supportsMainStorage(kind))return new EvalResult.Unavailable<>("UNSUPPORTED_ME_RESOURCE");
            var selector=read.mark()!=null?ResourceSelector.marked(kind,read.mark()):ResourceSelector.parse(kind,read.selector());var port=port(read.endpoint(),kind,0,-1,selector.exactKey(),()->endpoint(read.endpoint(),context));
            if(port instanceof PrimaryMeStoragePort me)me.discover(selector.discoveryKey());
            var amounts=port.read(128,new Prepaid(budget));if(amounts.status()!=ResourcePort.Status.KNOWN)return new EvalResult.Unavailable<>(amounts.status().name());
            long count=0;for(var amount:amounts.amounts())if(selector.matches(amount.key())) {
                if(read.type()==ValueType.CHEMICAL_KEY)return new EvalResult.Known<>(amount.key());
                if(read.type()==ValueType.ITEM_KEY||read.type()==ValueType.FLUID_KEY)return new EvalResult.Known<>(ResourceKeys.nativeKey(amount.key()));count=Math.addExact(count,amount.amount());
            }
            if(read.type()==ValueType.ITEM_KEY||read.type()==ValueType.FLUID_KEY||read.type()==ValueType.CHEMICAL_KEY)return new EvalResult.Unavailable<>("NO_MATCHING_KEY");
            return new EvalResult.Known<>(count);
        }catch(RuntimeException ex){return new EvalResult.Error<>("read.selector","RESOURCE_READ_ERROR:"+ex.getClass().getSimpleName());}
    }
    public void close(){capabilities.close();meSourceGrids.clear();}
}
