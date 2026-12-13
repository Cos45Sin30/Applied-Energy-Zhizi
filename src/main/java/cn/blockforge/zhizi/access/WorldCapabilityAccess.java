package cn.blockforge.zhizi.access;

import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import cn.blockforge.zhizi.membership.WorldClaimService;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;

/** Exact physical face caches; listener callbacks only mark dirty and never access a level. */
public final class WorldCapabilityAccess implements CapabilityAccess,AutoCloseable {
    private final ServerLevel level;private final DispatcherBlockEntity host;private final WorldClaimService claims;
    private final Map<CacheKey,SideCache> caches=new HashMap<>();
    private record CacheKey(UUID endpoint,UUID instance,BlockPos pos,Direction face,ResourcePort.Kind kind) { }
    private static final class SideCache {BlockCapabilityCache<?,Direction> cache;boolean live=true,dirty=true;}
    public WorldCapabilityAccess(ServerLevel level,DispatcherBlockEntity host) {
        this.level=level;this.host=host;this.claims=new WorldClaimService(level);
    }
    public ResourcePort<?> port(UUID endpoint,ResourcePort.Kind kind,Direction face){return port(endpoint,kind,face,0,-1,()->true);}
    public ResourcePort<ResourcePort.Key> port(UUID id,ResourcePort.Kind kind,Direction face,int first,int last,BooleanSupplier freshGate) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("SERVER_THREAD_REQUIRED");
        if(face==null)return new UnavailableResourcePort(ResourcePort.Status.UNSUPPORTED);
        if(!(claims.loaded(id) instanceof LogicEndpoint endpoint))return new UnavailableResourcePort(ResourcePort.Status.UNAVAILABLE);
        if(endpoint.targetFace()!=face)return new UnavailableResourcePort(ResourcePort.Status.STALE);
        return sidedPort(endpoint,kind,face,first,last,()->freshGate.getAsBoolean()&&endpoint.targetFace()==face);
    }
    public ResourcePort<ResourcePort.Key> port(EndpointRef.Interface ref,ResourcePort.Kind kind,int first,int last,BooleanSupplier freshGate) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("SERVER_THREAD_REQUIRED");
        if(!(claims.loaded(ref.endpointId()) instanceof LogicEndpoint endpoint))
            return new UnavailableResourcePort(ResourcePort.Status.UNAVAILABLE);
        Direction face=endpoint.machineFace(ref.face());
        return sidedPort(endpoint,kind,face,first,last,()->freshGate.getAsBoolean()&&endpoint.machineFace(ref.face())==face);
    }
    public ResourcePort<ResourcePort.Key> refundPort(UUID id,ResourcePort.Kind kind,Direction face,BooleanSupplier freshGate) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("SERVER_THREAD_REQUIRED");
        if(!(claims.loaded(id) instanceof LogicEndpoint endpoint))return new UnavailableResourcePort(ResourcePort.Status.UNAVAILABLE);
        if(face==null)return port(id,kind,endpoint.targetFace(),0,-1,freshGate);
        return sidedPort(endpoint,kind,face,0,-1,freshGate);
    }
    private ResourcePort<ResourcePort.Key> sidedPort(LogicEndpoint endpoint,ResourcePort.Kind kind,Direction face,
                                                     int first,int last,BooleanSupplier freshGate) {
        UUID id=endpoint.endpointId();
        BlockPos pos=endpoint.targetPosition().immutable();
        BooleanSupplier stillLive=()->freshGate.getAsBoolean()&&claims.loaded(id)==endpoint
            &&endpoint.targetPosition().equals(pos)&&endpoint.resourceGate(host).permitsExecution();
        var magic = ResourceKeys.Magic.forKind(kind);
        if (magic != null) return cn.blockforge.zhizi.compat.magic.MagicSupport.port(magic, level, pos, face, stillLive);
        if(kind==ResourcePort.Kind.CHEMICAL){
            return cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.port(level,pos,face,stillLive);
        }
        if(kind==ResourcePort.Kind.REDSTONE)return new UnavailableResourcePort(ResourcePort.Status.UNSUPPORTED);
        var key=new CacheKey(id,endpoint.instanceId(),pos,face,kind);
        caches.entrySet().removeIf(e->{var old=e.getKey();boolean stale=old.endpoint().equals(id)&&(!old.instance().equals(endpoint.instanceId())||!old.pos().equals(pos));if(stale)e.getValue().live=false;return stale;});
        SideCache side=caches.get(key);
        if(side==null) {
            if(caches.size()>=768)return new UnavailableResourcePort(ResourcePort.Status.INCOMPLETE);
            side=new SideCache();final SideCache captured=side;
            side.cache=switch(kind) {
                case ITEM -> BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK,level,pos,face,()->captured.live,()->captured.dirty=true);
                case FLUID -> BlockCapabilityCache.create(Capabilities.FluidHandler.BLOCK,level,pos,face,()->captured.live,()->captured.dirty=true);
                case FE -> BlockCapabilityCache.create(Capabilities.EnergyStorage.BLOCK,level,pos,face,()->captured.live,()->captured.dirty=true);
                default -> throw new IllegalArgumentException("UNSUPPORTED_RESOURCE");
            };caches.put(key,side);
        }
        final SideCache cached=side;
        return new NativeResourcePort(kind,()->{Object p=cached.cache.getCapability();cached.dirty=false;return p;},
            ()->cached.live&&level.isLoaded(pos),
            stillLive,first,last);
    }
    public void invalidate(UUID id) {caches.entrySet().removeIf(e->{if(e.getKey().endpoint().equals(id)){e.getValue().live=false;return true;}return false;});}
    public void close(){for(var c:caches.values())c.live=false;caches.clear();}
}
