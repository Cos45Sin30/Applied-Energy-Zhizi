package cn.blockforge.zhizi.membership;

import cn.blockforge.zhizi.blockentity.*;
import net.minecraft.server.level.ServerLevel;

/** Lifecycle bridge. Loading affects presence only; ownership is the SavedData authority. */
public final class MembershipRuntime {
    private MembershipRuntime() { }
    public static java.util.UUID deviceId(WorldDevice be) {
        if(be instanceof DispatcherBlockEntity dispatcher)return dispatcher.dispatcherId();
        if(be instanceof LogicEndpoint endpoint)return endpoint.endpointId();
        return be.instanceId();
    }
    public static MembershipStore.DeviceRecord descriptor(WorldDevice be) {
        DeviceRegistry.Kind kind=be instanceof DispatcherBlockEntity?DeviceRegistry.Kind.DISPATCHER:
            be instanceof LogicEndpoint?DeviceRegistry.Kind.LOGIC_INTERFACE:DeviceRegistry.Kind.DISPATCH_PANEL;
        var pos=be.getBlockPos();
        return new MembershipStore.DeviceRecord(be.instanceId(),deviceId(be),kind,be.getLevel().dimension().identifier().toString(),
            pos.getX(),pos.getY(),pos.getZ(),be.ownerId().orElse(null),null,false,false,be.mountSide());
    }
    public static boolean register(WorldDevice be) {
        if(!(be.getLevel() instanceof ServerLevel level) || be.isRemoved())return false;
        var data=ZhiziMembershipSavedData.get(level);if(!data.writable())return false;
        var core=data.core();
        // A BE mirror without its authoritative record can be a stale copy/crash snapshot.
        if(be instanceof LogicEndpoint endpoint && endpoint.ownerClaim().isPresent()
            && core.record(endpoint.endpointId()).isEmpty())return false;
        var result=core.register(descriptor(be));
        if(result!=MembershipStore.Code.OK)return false;
        if(be instanceof LogicEndpoint endpoint) {
            var claim=core.record(endpoint.endpointId()).orElseThrow().claim();
            if(!java.util.Objects.equals(claim,endpoint.ownerClaim().orElse(null)))
                endpoint.compareAndSetClaim(endpoint.ownerClaim().orElse(null),claim);
        }
        return true;
    }
    public static boolean certified(WorldDevice be) {
        if(!(be.getLevel() instanceof ServerLevel level)||be.isRemoved())return false;
        var data=ZhiziMembershipSavedData.get(level);if(!data.writable())return false;
        var record=data.core().instance(be.instanceId()).orElse(null);
        return record!=null && !record.removed()&&!record.quarantined() && same(record,be);
    }
    private static boolean same(MembershipStore.DeviceRecord record,WorldDevice be) {
        var p=be.getBlockPos();
        return record.deviceId().equals(deviceId(be)) && record.dimension().equals(be.getLevel().dimension().identifier().toString())
            && record.x()==p.getX()&&record.y()==p.getY()&&record.z()==p.getZ() && record.mountSide()==be.mountSide() && java.util.Objects.equals(record.owner(),be.ownerId().orElse(null));
    }
    private static boolean registeredAtThisLocation(ZhiziMembershipSavedData data,WorldDevice be) {
        if(!data.writable())return false;
        var record=data.core().instance(be.instanceId()).orElse(null);
        if(record==null)return false;
        var descriptor=descriptor(be);
        return record.deviceId().equals(descriptor.deviceId()) && record.kind()==descriptor.kind()
            && record.dimension().equals(descriptor.dimension()) && record.x()==descriptor.x()
            && record.y()==descriptor.y() && record.z()==descriptor.z() && record.mountSide()==descriptor.mountSide()
            && java.util.Objects.equals(record.owner(),descriptor.owner());
    }
    public static void unloaded(WorldDevice be) {
        if(be.getLevel() instanceof ServerLevel level) {
            var data=ZhiziMembershipSavedData.get(level);
            if(registeredAtThisLocation(data,be))data.core().unloaded(be.instanceId());
        }
    }
    public static void removed(WorldDevice be) {
        if(be.getLevel() instanceof ServerLevel level) {
            var data=ZhiziMembershipSavedData.get(level);
            if(registeredAtThisLocation(data,be))data.core().removed(be.instanceId());
        }
    }
}
