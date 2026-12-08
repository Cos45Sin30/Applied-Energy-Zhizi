package cn.blockforge.zhizi.membership;

import cn.blockforge.zhizi.ae.InterfaceConnectionMode;
import cn.blockforge.zhizi.ae.NodeRole;
import cn.blockforge.zhizi.blockentity.*;
import cn.blockforge.zhizi.management.AccessPolicy;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Authenticated world boundary around the pure claim store. No world scans or chunk tickets. */
public final class WorldClaimService implements ClaimService {
    private final ServerLevel level;
    private final ZhiziMembershipSavedData data;
    public WorldClaimService(ServerLevel level) {
        this.level=Objects.requireNonNull(level);
        if(!level.getServer().isSameThread())throw new IllegalStateException("SERVER_THREAD_REQUIRED");
        data=ZhiziMembershipSavedData.get(level);
    }
    private ServerPlayer actor(UUID id) {
        if(id==null)return null;
        var p=level.getServer().getPlayerList().getPlayer(id);
        return p!=null && p.isAlive() && !p.isSpectator() && p.serverLevel()==level?p:null;
    }
    public WorldDevice loaded(UUID deviceId) {
        if(!data.writable())return null;
        var record=data.core().record(deviceId).orElse(null);
        if(record==null||record.removed()||record.quarantined())return null;
        var dimension=level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(record.dimension())));
        if(dimension!=level)return null;
        var pos=new BlockPos(record.x(),record.y(),record.z());
        if(!dimension.isLoaded(pos))return null;
        var be=dimension.getBlockEntity(pos);
        Object occupant=record.mountSide()==null?be:be instanceof appeng.api.parts.IPartHost host?host.getPart(record.mountSide()):null;
        if(!(occupant instanceof WorldDevice device) || !record.instanceId().equals(device.instanceId())
            || !MembershipRuntime.deviceId(device).equals(deviceId) || !MembershipRuntime.certified(device))return null;
        return device;
    }
    @Override public MembershipSnapshot snapshot(UUID dispatcherId) {
        if(!data.writable())return new MembershipSnapshot(dispatcherId,0,List.of());
        var base=data.core().snapshot(dispatcherId);
        var dispatcher=loaded(dispatcherId);
        var rows=new ArrayList<MembershipSnapshot.Endpoint>();
        for(var endpoint:base.ownedEndpoints()) {
            var be=loaded(endpoint.endpointId());
            if(be instanceof LogicEndpoint logic && dispatcher instanceof DispatcherBlockEntity host) {
                var proof=logic.resourceGate(host);
                rows.add(new MembershipSnapshot.Endpoint(endpoint.endpointId(),endpoint.instanceId(),endpoint.ownerClaim(),
                    proof.permitsExecution()?MembershipSnapshot.Availability.ONLINE:MembershipSnapshot.Availability.UNKNOWN,
                    proof.permitsExecution()?"ONLINE":proof.fault().name()));
            } else rows.add(endpoint);
        }
        return new MembershipSnapshot(dispatcherId,base.membershipRevision(),rows);
    }
    private Result denied(Code code,UUID dispatcher) {return new Result(code,new MembershipSnapshot(dispatcher,0,List.of()));}
    private Result result(MembershipStore.Code code,UUID dispatcher) {
        Code mapped;try {mapped=Code.valueOf(code.name());}catch(IllegalArgumentException ex){mapped=Code.UNKNOWN;}
        return new Result(mapped,snapshot(dispatcher));
    }
    private Code identityGate(UUID actor,UUID dispatcherId,UUID endpointId) {
        if(actor(actor)==null)return Code.NOT_AUTHORIZED;
        if(!data.writable())return Code.UNKNOWN;
        var d=data.core().record(dispatcherId).orElse(null);var e=data.core().record(endpointId).orElse(null);
        if(d==null||e==null)return Code.UNKNOWN;
        if(!data.core().allowed(actor,d.instanceId(),AccessPolicy.Permission.EDIT)
            || !data.core().allowed(actor,e.instanceId(),AccessPolicy.Permission.EDIT))return Code.NOT_AUTHORIZED;
        if(!(loaded(dispatcherId) instanceof DispatcherBlockEntity) || !(loaded(endpointId) instanceof LogicEndpoint))return Code.UNLOADED;
        return Code.OK;
    }
    /** Mode must already follow the real physical wiring. */
    private Code physicalGate(UUID dispatcherId,UUID endpointId) {
        if(!(loaded(dispatcherId) instanceof DispatcherBlockEntity dispatcher)
            || !(loaded(endpointId) instanceof LogicEndpoint endpoint))return Code.UNLOADED;
        if(!dispatcher.primaryActive() || !endpoint.communicationReady())return Code.UNKNOWN;
        if(endpoint.modeFault()!=cn.blockforge.zhizi.ae.NetworkGateSnapshot.Fault.NONE)return Code.UNKNOWN;
        var grid=endpoint.currentGrid(NodeRole.PRIMARY).orElse(null);
        if(endpoint.connectionMode()==InterfaceConnectionMode.DELEGATED) {
            return dispatcher.networkGate().permitsExecution() && dispatcher.isSecondaryGrid(grid)?Code.OK:Code.GRID_MISMATCH;
        }
        if(endpoint.connectionMode()==InterfaceConnectionMode.DIRECT_COUNTED) {
            return endpoint.nodeActive(NodeRole.PRIMARY) && dispatcher.isDonorGrid(grid)?Code.OK:Code.GRID_MISMATCH;
        }
        return Code.UNKNOWN;
    }
    private void updateMirror(UUID endpointId) {
        var be=loaded(endpointId);
        if(be instanceof LogicEndpoint endpoint) {
            var claim=data.core().record(endpointId).orElseThrow().claim();
            endpoint.compareAndSetClaim(endpoint.ownerClaim().orElse(null),claim);
        }
    }
    @Override public Result bind(UUID actor,UUID dispatcherId,UUID endpointId,long expected) {
        Code gate=identityGate(actor,dispatcherId,endpointId);if(gate!=Code.OK)return denied(gate,dispatcherId);
        if(data.core().revision(dispatcherId)!=expected)return result(MembershipStore.Code.REVISION_CONFLICT,dispatcherId);
        var claim=data.core().record(endpointId).orElseThrow().claim();
        if(dispatcherId.equals(claim))return result(MembershipStore.Code.OK,dispatcherId);
        gate=physicalGate(dispatcherId,endpointId);if(gate!=Code.OK)return denied(gate,dispatcherId);
        var code=data.core().bind(actor,dispatcherId,endpointId,expected);
        if(code==MembershipStore.Code.OK) {
            updateMirror(endpointId);
            if(loaded(endpointId) instanceof LogicInterfaceBlockEntity legacy)legacy.retainTargetOnBind();
        }
        return result(code,dispatcherId);
    }
    public void autoBind(UUID actor,DispatcherBlockEntity dispatcher,LogicEndpoint endpoint) {
        var owner=endpoint.ownerId();
        if(owner.isEmpty()||!owner.equals(dispatcher.ownerId())||endpoint.logic().autoBindSuppressed()
            ||!data.writable())return;
        var machine=endpoint.targetPosition();
        if(!level.isLoaded(machine)||level.getBlockState(machine).isAir())return;
        var record=data.core().record(endpoint.endpointId()).orElse(null);
        if(record==null)return;
        if(record.claim()!=null) {
            var id = dispatcher.dispatcherId();
            if (data.core().canRecoverClaim(id, record) && identityGate(actor, id, endpoint.endpointId()) == Code.OK
                && migrationPhysicalGate(id, endpoint.endpointId(), record.claim()) == Code.OK
                && data.core().recoverClaim(actor, id, endpoint.endpointId(), data.core().revision(id)) == MembershipStore.Code.OK)
                updateMirror(endpoint.endpointId());
            return;
        }
        if (endpoint.ownerClaim().isPresent()) return;
        if(endpoint.connectionMode()==InterfaceConnectionMode.DIRECT_COUNTED) {
            var grid=endpoint.currentGrid(NodeRole.PRIMARY).orElse(null);
            if(grid==null)return;
            var candidates=cn.blockforge.zhizi.ae.AeGridDirectory.dispatchers(grid,NodeRole.PRIMARY);
            if(candidates.size()!=1||candidates.getFirst()!=dispatcher)return;
        }
        bind(actor,dispatcher.dispatcherId(),endpoint.endpointId(),data.core().revision(dispatcher.dispatcherId()));
    }
    @Override public Result release(UUID actor,UUID dispatcherId,UUID endpointId,long expected) {
        // Explicit release needs identity+authorization, not current shared Grid; no resource effects.
        Code gate=identityGate(actor,dispatcherId,endpointId);if(gate!=Code.OK)return denied(gate,dispatcherId);
        var code=data.core().release(actor,dispatcherId,endpointId,expected);
        if(code==MembershipStore.Code.OK) {
            updateMirror(endpointId);
            if(loaded(endpointId) instanceof LogicEndpoint endpoint)endpoint.logic().suppressAutoBind();
        }
        return result(code,dispatcherId);
    }
    private Code migrationPhysicalGate(UUID nextDispatcher,UUID endpointId,UUID expectedOldClaim) {
        if(!(loaded(nextDispatcher) instanceof DispatcherBlockEntity dispatcher)
            || !(loaded(endpointId) instanceof LogicEndpoint endpoint))return Code.UNLOADED;
        if(!endpoint.ownerClaim().filter(expectedOldClaim::equals).isPresent())return Code.OWNER_MISMATCH;
        var node=endpoint.node(NodeRole.PRIMARY);
        if(!dispatcher.primaryActive() || node==null || !node.hasGridBooted() || !endpoint.physicallyConnected(NodeRole.PRIMARY))return Code.UNKNOWN;
        var grid=node.getGrid();
        if(dispatcher.isSecondaryGrid(grid)) {
            var audit=cn.blockforge.zhizi.ae.DownstreamPolicy.audit(grid);
            return dispatcher.networkGate().permitsExecution() && audit.supported() && audit.anchor().host()==dispatcher
                ?Code.OK:Code.GRID_MISMATCH;
        }
        if(dispatcher.isDonorGrid(grid) && node.isActive()) {
            for(var owner:cn.blockforge.zhizi.ae.AeGridDirectory.dispatchers(grid,NodeRole.SECONDARY))return Code.GRID_MISMATCH;
            return Code.OK;
        }
        return Code.GRID_MISMATCH;
    }
    @Override public Result transfer(UUID actor,UUID oldDispatcher,UUID nextDispatcher,UUID endpoint,long expectedOld,long expectedNew) {
        var gate=identityGate(actor,oldDispatcher,endpoint);if(gate!=Code.OK)return denied(gate,oldDispatcher);
        gate=identityGate(actor,nextDispatcher,endpoint);if(gate!=Code.OK)return denied(gate,oldDispatcher);
        gate=migrationPhysicalGate(nextDispatcher,endpoint,oldDispatcher);if(gate!=Code.OK)return denied(gate,oldDispatcher);
        var code=data.core().transfer(actor,oldDispatcher,nextDispatcher,endpoint,expectedOld,expectedNew);
        if(code==MembershipStore.Code.OK)updateMirror(endpoint);
        return result(code,nextDispatcher);
    }
    public MembershipStore.Code grant(UUID actor,UUID instance,UUID target,AccessPolicy.Permission permission) {
        if(actor(actor)==null||!data.writable())return MembershipStore.Code.NOT_AUTHORIZED;
        return data.core().grant(actor,instance,target,permission);
    }
    public MembershipStore.Code revoke(UUID actor,UUID instance,UUID target) {
        if(actor(actor)==null||!data.writable())return MembershipStore.Code.NOT_AUTHORIZED;
        return data.core().revoke(actor,instance,target);
    }
}
