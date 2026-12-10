package cn.blockforge.zhizi.blockentity;

import appeng.api.networking.GridFlags;
import cn.blockforge.zhizi.access.EndpointRef.Face;
import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.config.ExecutionLimits;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import static cn.blockforge.zhizi.ae.NetworkGateSnapshot.Fault;

/** Shared authority, physical mode transitions and redstone leases for both endpoint hosts. */
public final class LogicEndpointState {
    private final LogicEndpoint endpoint;
    public LogicEndpointState(LogicEndpoint endpoint) { this.endpoint=endpoint; }
    private UUID endpointId=UUID.randomUUID(),ownerClaim;
    private InterfaceConnectionMode mode=InterfaceConnectionMode.VERIFYING;
    private InterfaceConnectionMode lastConfirmedMode=InterfaceConnectionMode.DIRECT_COUNTED;
    private boolean portWithdrawn,autoBindSuppressed;
    private long modeRevision,lastRebuild=Long.MIN_VALUE,proofSince=Long.MIN_VALUE;
    private ProofKey candidate;
    private Fault fault=Fault.VERIFYING;
    private final cn.blockforge.zhizi.runtime.RedstoneLeases signalLeases=new cn.blockforge.zhizi.runtime.RedstoneLeases();
    private final UUID signalRegistration=UUID.randomUUID();
    private DispatcherBlockEntity signalHost,committedSignalHost;
    private cn.blockforge.zhizi.transfer.TransferService.Context signalProof,committedSignalProof;
    private cn.blockforge.zhizi.runtime.RedstoneLeases.Lease committedSignalLease;
    private boolean needsSignalReassert;
    private record ProofKey(Object grid,UUID anchor,long physicalRevision,long policyRevision) { }
    private record Assessment(InterfaceConnectionMode desired,DispatcherBlockEntity anchor,long revision,Fault fault,ProofKey key) { }

    public boolean portWithdrawn() { return portWithdrawn; }
    public UUID endpointId() { return endpointId; }
    public Optional<UUID> ownerClaim() { return Optional.ofNullable(ownerClaim); }
    private String sfmIconLabel;
    public Optional<String> displaySfmLabel() { return Optional.ofNullable(sfmIconLabel); }
    public void setDisplaySfmLabel(String label) {
        if (label.length() > 64 || label.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("SFM_LABEL");
        sfmIconLabel = label.isEmpty() ? null : label;
        endpoint.setChanged();
    }
    private final java.util.Set<String> sfmLabels = new java.util.TreeSet<>();
    public java.util.Set<String> sfmLabels() { return java.util.Set.copyOf(sfmLabels); }
    public void editSfmLabel(String label, boolean remove) {
        if (label.isBlank() || label.length() > 64 || label.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("SFM_LABEL");
        if (!remove && sfmLabels.size() >= 128 && !sfmLabels.contains(label)) throw new IllegalArgumentException("SFM_LABEL_LIMIT");
        if (remove ? sfmLabels.remove(label) : sfmLabels.add(label)) {
            if (remove && label.equals(sfmIconLabel)) sfmIconLabel = null;
            endpoint.setChanged();
        }
    }

    public InterfaceConnectionMode connectionMode() { return mode; }
    public InterfaceConnectionMode lastConfirmedMode() { return lastConfirmedMode; }
    public long modeRevision() { return modeRevision; }
    public Fault modeFault() { return fault; }
    public boolean autoBindSuppressed() { return autoBindSuppressed; }
    public void suppressAutoBind() { autoBindSuppressed=true;endpoint.setChanged(); }
    public void invalidate(boolean topology) {
        modeRevision++;
        if(topology) {
            mode=InterfaceConnectionMode.VERIFYING;fault=Fault.VERIFYING;
            proofSince=Long.MIN_VALUE;candidate=null;
        }
        revokeResourceLease();
    }
    public UUID runtimeSignalRegistration() {return signalRegistration;}
    private void signalChanged() {cn.blockforge.zhizi.runtime.WorldRuntimeQueue.trackSignal(endpoint);}
    /** Authority loss is immediately visible as zero, independently of the bounded notification retry. */
    public void revokeResourceLease() {
        boolean hadOutput=signalLeases.winner().isPresent()||committedSignalLease!=null||signalProof!=null;
        signalLeases.clear();signalProof=null;signalHost=null;
        committedSignalLease=null;committedSignalProof=null;committedSignalHost=null;
        if(hadOutput||needsSignalReassert)signalChanged();
    }
    public boolean setRuntimeLease(DispatcherBlockEntity dispatcher,cn.blockforge.zhizi.transfer.TransferService.Context proof,
                                   UUID rule,int signal,long deadline,Face face) {
        if(!(endpoint.getLevel() instanceof net.minecraft.server.level.ServerLevel server) || !server.getServer().isSameThread()
            || signal<0 || signal>15 || !validOutputFace(face)
            || proof.gameTime()!=server.getGameTime() || deadline<=server.getGameTime()
            || !dispatcher.runtimeGate() || !resourceGate(dispatcher).permitsExecution()
            || !dispatcher.instanceId().equals(proof.dispatcherInstance()) || !dispatcher.dispatcherId().equals(proof.dispatcherId())
            || dispatcher.programs().revision()!=proof.programRevision() || !dispatcher.programs().enabled()
            || dispatcher.primaryEpoch()!=proof.primaryEpoch() || dispatcher.secondaryEpoch()!=proof.secondaryEpoch()
            || dispatcher.networkGate().policyRevision()!=proof.policyRevision()
            || !Objects.equals(proof.endpointPolicyRevisions().get(endpointId),resourceGate(dispatcher).policyRevision())
            || !Objects.equals(proof.endpointInstances().get(endpointId),endpoint.instanceId())
            || !Objects.equals(proof.endpointModeRevisions().get(endpointId),modeRevision))return false;
        var data=cn.blockforge.zhizi.membership.ZhiziMembershipSavedData.get(server);
        if(!data.writable() || data.core().revision(dispatcher.dispatcherId())!=proof.membershipRevision()
            || !data.access().allowed(proof.actor(),endpoint.instanceId(),cn.blockforge.zhizi.management.AccessPolicy.Permission.EDIT)
            || !data.access().allowed(proof.actor(),dispatcher.instanceId(),cn.blockforge.zhizi.management.AccessPolicy.Permission.EDIT)
            || !data.core().record(endpointId).map(record->dispatcher.dispatcherId().equals(record.claim())).orElse(false))return false;
        if(signalHost!=null && signalHost!=dispatcher)revokeResourceLease();
        signalHost=dispatcher;signalProof=proof;
        signalLeases.set(dispatcher.dispatcherId(),proof.programRevision(),rule,signal,deadline,face);signalChanged();return true;
    }
    public void revokeRuntimeRule(DispatcherBlockEntity dispatcher,UUID rule) {
        if(signalHost==dispatcher){signalLeases.revokeRule(rule);signalChanged();}
    }
    public void clearRuntimeLeases(DispatcherBlockEntity dispatcher) {
        if(signalHost==dispatcher||committedSignalHost==dispatcher)revokeResourceLease();
    }
    private boolean signalAuthority(DispatcherBlockEntity host,cn.blockforge.zhizi.transfer.TransferService.Context proof,boolean committedRead) {
        if(!(endpoint.getLevel() instanceof net.minecraft.server.level.ServerLevel server) || endpoint.isRemoved() || host==null || proof==null
            || host.isRemoved() || host.getLevel()!=endpoint.getLevel()
            || !host.programs().enabled() || host.programs().revision()!=proof.programRevision()
            || host.primaryEpoch()!=proof.primaryEpoch() || host.secondaryEpoch()!=proof.secondaryEpoch()
            || !host.instanceId().equals(proof.dispatcherInstance()) || modeRevision!=proof.endpointModeRevisions().getOrDefault(endpointId,-1L))return false;
        var network=committedRead?host.committedSignalNetworkGate():host.networkGate();
        if(!(committedRead?host.committedSignalGate(network):host.runtimeGate()))return false;
        var gate=resourceGate(host,network,committedRead?endpoint.signalServiceRecent():endpoint.serviceTickCurrent());
        if(!gate.permitsExecution())return false;
        var data=cn.blockforge.zhizi.membership.ZhiziMembershipSavedData.get(server);
        return data.writable() && data.core().revision(host.dispatcherId())==proof.membershipRevision()
            && data.access().allowed(proof.actor(),host.instanceId(),cn.blockforge.zhizi.management.AccessPolicy.Permission.EDIT)
            && data.access().allowed(proof.actor(),endpoint.instanceId(),cn.blockforge.zhizi.management.AccessPolicy.Permission.EDIT)
            && Objects.equals(ownerClaim,host.dispatcherId())
            && proof.policyRevision()==network.policyRevision()
            && Objects.equals(proof.endpointPolicyRevisions().get(endpointId),gate.policyRevision());
    }
    /** Queries expose only the last shared commit; current authority can always revoke it immediately. */
    public int runtimeSignal() {
        var lease=committedSignalLease;
        if(endpoint.getLevel()==null||endpoint.getLevel().isClientSide()||lease==null)return 0;
        if(!validOutputFace(lease.face())||!signalAuthority(committedSignalHost,committedSignalProof,true)||endpoint.getLevel().getGameTime()>=lease.expiresAt()){
            if(lease.level()>0){needsSignalReassert=true;signalChanged();}return 0;
        }
        return lease.level();
    }
    public boolean runtimeSignalsBelongToAnother(DispatcherBlockEntity dispatcher) {
        return signalHost!=null&&signalHost!=dispatcher||committedSignalHost!=null&&committedSignalHost!=dispatcher;
    }
    public boolean runtimeSignalsSettledZero() {return signalLeases.winner().isEmpty()&&committedSignalLease==null;}
    public Optional<cn.blockforge.zhizi.runtime.RedstoneLeases.Lease> runtimeLease() {
        if(committedSignalLease==null||!validOutputFace(committedSignalLease.face())||!signalAuthority(committedSignalHost,committedSignalProof,true)
            ||endpoint.getLevel().getGameTime()>=committedSignalLease.expiresAt())return Optional.empty();
        return Optional.of(committedSignalLease);
    }
    /** Called for every tracked interface only after all level work and host watchdogs have finished. */
    public void commitRuntimeSignal() {
        if(endpoint.getLevel()==null||endpoint.getLevel().isClientSide())return;
        signalLeases.revokeWhere(lease->!validOutputFace(lease.face()));
        boolean gate=signalAuthority(signalHost,signalProof,false);
        long revision=signalHost==null?-1:signalHost.programs().revision();
        signalLeases.output(endpoint.getLevel().getGameTime(),gate,revision);
        var winner=signalLeases.winner().orElse(null);
        committedSignalLease=winner;committedSignalHost=winner==null?null:signalHost;committedSignalProof=winner==null?null:signalProof;
        if(!gate||winner==null){signalProof=null;signalHost=null;}
        if(winner==null||winner.level()==0)needsSignalReassert=false;
    }
    private boolean validOutputFace(Face face) { return face==null||endpoint.machineFace(face)==endpoint.targetFace(); }
    public boolean runtimeSignalReassertNeeded() {return needsSignalReassert;}
    public void runtimeSignalNotificationSent() {needsSignalReassert=false;}
    /** Scheduling only: the independent level queue owns commit, dedup and guaranteed zero retries. */
    public void runtimeSignalWatchdog() {
        if(!runtimeSignalsSettledZero()||needsSignalReassert)signalChanged();
    }
    public void onServiceBudgetExceeded() {
        if(!portWithdrawn) {portWithdrawn=true;endpoint.withdrawEndpointNode();}
        mode=InterfaceConnectionMode.QUARANTINED;fault=Fault.LIMIT_EXCEEDED;revokeResourceLease();
    }
    private Assessment assess() {
        var n=endpoint.node(NodeRole.PRIMARY);
        if(n==null || !endpoint.physicallyConnected(NodeRole.PRIMARY))return failure(Fault.DISCONNECTED);
        var grid=n.getGrid();var policy=DownstreamPolicy.audit(grid);
        if(!n.hasGridBooted())return failure(Fault.BOOTING);
        if(policy.supported()) {
            var anchor=policy.anchor().host();
            if(anchor.networkShorted())return failure(Fault.GRID_SHORT);
            if(ownerClaim!=null && !ownerClaim.equals(anchor.dispatcherId()))return failure(Fault.OWNER_MISMATCH);
            return new Assessment(InterfaceConnectionMode.DELEGATED,anchor,policy.revision(),Fault.NONE,
                new ProofKey(grid,anchor.dispatcherId(),anchor.physicalRevision(),policy.revision()));
        }
        if(!policy.provesMain())return failure(policy.fault());
        DispatcherBlockEntity directAnchor=null;
        int count=0;
        for(var owner:grid.getMachines(DispatcherNodeOwner.class)) {
            if(++count>ExecutionLimits.DOWNSTREAM_AUDIT_NODES)return failure(Fault.LIMIT_EXCEEDED);
            if(!owner.valid() || owner.node().getGrid()!=grid)return failure(Fault.UNKNOWN);
            if(owner.role()==NodeRole.SECONDARY||owner.host().networkShorted())return failure(Fault.GRID_SHORT);
            if(ownerClaim!=null && ownerClaim.equals(owner.host().dispatcherId()))directAnchor=owner.host();
        }
        if(ownerClaim!=null && directAnchor==null)return failure(Fault.OWNER_MISMATCH);
        long p=directAnchor==null?0:directAnchor.physicalRevision();
        return new Assessment(InterfaceConnectionMode.DIRECT_COUNTED,directAnchor,policy.revision(),Fault.NONE,
            new ProofKey(grid,directAnchor==null?null:directAnchor.dispatcherId(),p,policy.revision()));
    }
    private Assessment failure(Fault reason) { return new Assessment(InterfaceConnectionMode.QUARANTINED,null,0,reason,null); }
    public void tickDevice() {
        long now=endpoint.getLevel().getGameTime();
        if(portWithdrawn) {requestRebuild(now);return;}
        var assessment=assess();
        if(assessment.fault()!=Fault.NONE) {
            fault=assessment.fault();mode=InterfaceConnectionMode.QUARANTINED;revokeResourceLease();
            proofSince=Long.MIN_VALUE;candidate=null;
            return;
        }
        if(!Objects.equals(candidate,assessment.key()) || proofSince==Long.MIN_VALUE) {
            candidate=assessment.key();proofSince=now;mode=InterfaceConnectionMode.VERIFYING;fault=Fault.VERIFYING;
        }
        if(!InterfaceConnectionMode.stable(proofSince,now,ExecutionLimits.MODE_STABLE_TICKS)) {
            mode=InterfaceConnectionMode.VERIFYING;fault=Fault.VERIFYING;return;
        }
        var n=endpoint.node(NodeRole.PRIMARY);
        if(n==null || n.hasFlag(GridFlags.REQUIRE_CHANNEL)) {
            mode=InterfaceConnectionMode.QUARANTINED;fault=Fault.MODE_MISMATCH;return;
        }
        if(mode!=assessment.desired() || lastConfirmedMode!=assessment.desired()) {modeRevision++;endpoint.setChanged();}
        mode=assessment.desired();fault=Fault.NONE;lastConfirmedMode=mode;
    }
    private void requestRebuild(long now) {
        mode=InterfaceConnectionMode.QUARANTINED;fault=Fault.VERIFYING;revokeResourceLease();
        if(!InterfaceConnectionMode.rebuildDue(lastRebuild,now,ExecutionLimits.MODE_REBUILD_INTERVAL))return;
        if(!endpoint.takeEndpointRebuildBudget()) {fault=Fault.LIMIT_EXCEEDED;return;}
        portWithdrawn=false;lastRebuild=now;modeRevision++;
        endpoint.rebuildEndpointNode();
    }
    /** Physical-mode proof plus persistent claim. C2 authenticates every mutation of ownerClaim. */
    public NetworkGateSnapshot resourceGate(DispatcherBlockEntity dispatcher) {
        return resourceGate(dispatcher,dispatcher.networkGate(),endpoint.serviceTickCurrent());
    }
    private NetworkGateSnapshot resourceGate(DispatcherBlockEntity dispatcher,NetworkGateSnapshot upstream,boolean admitted) {
        var assessment=assess();long now=endpoint.getLevel()==null?Long.MIN_VALUE:endpoint.getLevel().getGameTime();
        Fault reason=Fault.NONE;
        if(upstream.fault()==Fault.GRID_SHORT || upstream.fault()==Fault.PRIVATE_GRID_CONFLICT)reason=upstream.fault();
        else if(!dispatcher.primaryActive())reason=Fault.PRIMARY_INACTIVE;
        else if(ownerClaim==null)reason=Fault.UNBOUND;
        else if(!ownerClaim.equals(dispatcher.dispatcherId()))reason=Fault.OWNER_MISMATCH;
        else if(!admitted)reason=Fault.LIMIT_EXCEEDED;
        else if(assessment.fault()!=Fault.NONE)reason=assessment.fault();
        else if(mode!=assessment.desired() || !Objects.equals(candidate,assessment.key()) || fault!=Fault.NONE)reason=Fault.MODE_MISMATCH;
        else if(!endpoint.targetResolved() || !endpoint.communicationConnected())reason=Fault.ENDPOINT_INACTIVE;
        else if(mode==InterfaceConnectionMode.DELEGATED) {
            if(assessment.anchor()!=dispatcher || !upstream.permitsExecution()
                || !dispatcher.isSecondaryGrid(endpoint.currentGrid(NodeRole.PRIMARY).orElse(null)))
                reason=upstream.fault()==Fault.NONE?Fault.MODE_MISMATCH:upstream.fault();
        } else if(mode==InterfaceConnectionMode.DIRECT_COUNTED) {
            if(assessment.anchor()!=dispatcher || !dispatcher.isDonorGrid(endpoint.currentGrid(NodeRole.PRIMARY).orElse(null))
                || !endpoint.nodeActive(NodeRole.PRIMARY) || endpoint.node(NodeRole.PRIMARY).hasFlag(GridFlags.REQUIRE_CHANNEL))reason=Fault.MODE_MISMATCH;
        } else reason=Fault.MODE_MISMATCH;
        return new NetworkGateSnapshot(dispatcher.primaryEpoch(),dispatcher.secondaryEpoch(),modeRevision,
            assessment.revision(),now,dispatcher.primaryActive(),reason==Fault.NONE,reason);
    }
    /** C2 service seam: caller must check both ACLs/CAS; this never creates physical delegation. */
    public boolean compareAndSetClaim(UUID expected,UUID next) {
        if(!Objects.equals(ownerClaim,expected))return false;
        ownerClaim=next;endpoint.claimChanged();endpoint.setChanged();return true;
    }
    public void save(CompoundTag tag) {
        if (sfmIconLabel != null) tag.putString("sfmIconLabel", sfmIconLabel);
        if (!sfmLabels.isEmpty()) {
            var labels = new net.minecraft.nbt.ListTag();
            sfmLabels.forEach(label -> labels.add(net.minecraft.nbt.StringTag.valueOf(label)));
            tag.put("sfmLabels", labels);
        }
        tag.store("endpointId", net.minecraft.core.UUIDUtil.CODEC, endpointId);
        if(ownerClaim!=null)tag.store("ownerClaim", net.minecraft.core.UUIDUtil.CODEC, ownerClaim);
        if(autoBindSuppressed)tag.putBoolean("autoBindSuppressed",true);
        tag.putLong("modeRevision",modeRevision);tag.putString("lastConfirmedMode",lastConfirmedMode.name());
    }
    public void load(CompoundTag tag) {
        sfmLabels.clear();
        var labels = tag.getListOrEmpty("sfmLabels");
        for (int i = 0; i < Math.min(labels.size(), 128); i++) {
            var label = labels.getStringOr(i, "");
            if (!label.isBlank() && label.length() <= 64 && label.codePoints().noneMatch(Character::isISOControl))
                sfmLabels.add(label);
        }
        revokeResourceLease();
        signalLeases.clear();signalHost=null;signalProof=null;
        committedSignalLease=null;committedSignalHost=null;committedSignalProof=null;needsSignalReassert=false;
        if(tag.read("endpointId", net.minecraft.core.UUIDUtil.CODEC).isPresent())endpointId=tag.read("endpointId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        ownerClaim=tag.read("ownerClaim", net.minecraft.core.UUIDUtil.CODEC).isPresent()?tag.read("ownerClaim", net.minecraft.core.UUIDUtil.CODEC).orElseThrow():null;
        autoBindSuppressed=tag.getBooleanOr("autoBindSuppressed", false);
        try {lastConfirmedMode=InterfaceConnectionMode.valueOf(tag.getStringOr("lastConfirmedMode", ""));}
        catch(IllegalArgumentException exception) {lastConfirmedMode=InterfaceConnectionMode.DIRECT_COUNTED;}
        modeRevision=tag.getLongOr("modeRevision", 0L)+1;mode=InterfaceConnectionMode.VERIFYING;fault=Fault.VERIFYING;
        portWithdrawn=false;candidate=null;proofSince=Long.MIN_VALUE;
        var selected = tag.getStringOr("sfmIconLabel", "");
        sfmIconLabel = selected.isBlank() || selected.length() > 64 || selected.codePoints().anyMatch(Character::isISOControl) ? null : selected;
    }
}
