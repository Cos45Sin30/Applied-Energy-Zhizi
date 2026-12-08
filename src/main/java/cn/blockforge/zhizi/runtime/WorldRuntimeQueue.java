package cn.blockforge.zhizi.runtime;

import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Work, commit, notifications, then prepaid next-step input sampling; no world scan or chunk tickets. */
@EventBusSubscriber(modid="zhizi")
public final class WorldRuntimeQueue {
    private WorldRuntimeQueue() { }
    private static final Map<ServerLevel,State> LEVELS=new WeakHashMap<>();
    private static final class State {
        final FairRuntimeQueue queue=new FairRuntimeQueue();
        final Map<UUID,WeakReference<DispatcherRuntime>> loaded=new HashMap<>();
        final Map<UUID,SignalSite> signals=new LinkedHashMap<>();
        final List<Runnable> inputSamples=new ArrayList<>();
        boolean processing;
    }
    /** Notification obligation survives runtime unregister and even the interface weak reference disappearing. */
    private static final class SignalSite {
        final WeakReference<LogicEndpoint> endpoint;
        final BlockPos position,target;final Block source;
        long lastNotify=Long.MIN_VALUE;
        int notified;
        boolean deferredUnloadedNotification;
        SignalSite(LogicEndpoint be){
            endpoint=new WeakReference<>(be);position=be.getBlockPos().immutable();target=be.targetPosition().immutable();source=be.getLevel().getBlockState(position).getBlock();
        }
    }
    private static State state(ServerLevel level){return LEVELS.computeIfAbsent(level,key->new State());}
    public static void register(ServerLevel level,DispatcherRuntime runtime){
        var state=state(level);state.loaded.put(runtime.instanceId(),new WeakReference<>(runtime));state.queue.register(runtime.instanceId());
    }
    public static void unregister(ServerLevel level,DispatcherRuntime runtime){
        var state=LEVELS.get(level);if(state==null)return;
        var ref=state.loaded.get(runtime.instanceId());if(ref!=null&&ref.get()!=runtime)return;
        state.loaded.remove(runtime.instanceId());state.queue.unregister(runtime.instanceId());
        // Do not discard pending zero notifications when the last program host closes.
        discardIfEmpty(level,state);
    }
    public static void trackSignal(LogicEndpoint endpoint){
        if(endpoint.getLevel() instanceof ServerLevel level){
            var state=state(level);
            state.signals.computeIfAbsent(endpoint.runtimeSignalRegistration(),key->new SignalSite(endpoint));
        }
    }
    /** Called only after charging this actual future signal query to the shared local/world budget. */
    public static boolean sampleInput(ServerLevel level,Runnable sample){
        var state=state(level);
        if(state.inputSamples.size()>=256)return false;
        state.inputSamples.add(Objects.requireNonNull(sample));return true;
    }
    private static void discardIfEmpty(ServerLevel level,State state){
        if(!state.processing&&state.loaded.isEmpty()&&state.signals.isEmpty()&&state.inputSamples.isEmpty())LEVELS.remove(level);
    }
    @SubscribeEvent public static void afterLevelTick(LevelTickEvent.Post event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var state=LEVELS.get(level);if(state==null||state.processing)return;
        state.processing=true;
        try {
            state.queue.run(level.getGameTime(),(id,budget)->{
                var reference=state.loaded.get(id);var runtime=reference==null?null:reference.get();
                if(runtime==null){state.loaded.remove(id);state.queue.unregister(id);return;}
                runtime.wake(budget);
            });
            // Every registered host checks authority, including work skipped by the finite business budget.
            for(var reference:List.copyOf(state.loaded.values())){
                var runtime=reference.get();if(runtime!=null)runtime.watchdog();
            }
            // No signal becomes visible until every dispatcher has finished evaluation and staged its writes.
            var sites=List.copyOf(state.signals.entrySet());
            for(var entry:sites){
                var endpoint=entry.getValue().endpoint.get();
                if(endpoint!=null&&endpoint.getLevel()==level)endpoint.commitRuntimeSignal();
            }
            // Commit all outputs before any synchronous neighbor callback can observe them.
            for(var entry:sites)flush(level,state,entry.getKey(),entry.getValue());
            // Samples taken after this shared commit become inputs only for the next gameTime.
            var samples=List.copyOf(state.inputSamples);state.inputSamples.clear();
            for(var sample:samples)sample.run();
        } finally {state.processing=false;discardIfEmpty(level,state);}
    }
    private static boolean endpointPresent(ServerLevel level,BlockPos pos,LogicEndpoint endpoint) {
        var entity=level.getBlockEntity(pos);
        return endpoint.mountSide()==null?entity==endpoint:
            entity instanceof appeng.api.parts.IPartHost host && host.getPart(endpoint.mountSide())==endpoint;
    }
    private static void flush(ServerLevel level,State state,UUID id,SignalSite site){
        var endpoint=site.endpoint.get();
        boolean live=endpoint!=null&&endpoint.getLevel()==level&&!endpoint.isRemoved()
            &&level.isLoaded(site.position)&&endpointPresent(level,site.position,endpoint);
        int current=live?endpoint.runtimeSignal():0;
        boolean reassert=live&&endpoint.runtimeSignalReassertNeeded();
        boolean sourceLoaded=level.isLoaded(site.position),targetLoaded=level.isLoaded(site.target);
        if((current!=site.notified||reassert||site.deferredUnloadedNotification&&sourceLoaded&&targetLoaded)
            &&site.lastNotify!=level.getGameTime()){
            site.lastNotify=level.getGameTime();site.notified=current;
            site.deferredUnloadedNotification=!sourceLoaded||!targetLoaded;
            if(endpoint!=null)endpoint.runtimeSignalNotificationSent();
            // Exactly one pair per site/gameTime. The second fan-out updates consumers of the strong target.
            if(sourceLoaded)level.updateNeighborsAt(site.position,site.source);
            if(targetLoaded)level.updateNeighborsAt(site.target,site.source);
        }
        // Re-evaluate after notification callbacks, which can close the host or revoke this endpoint synchronously.
        live=endpoint!=null&&endpoint.getLevel()==level&&!endpoint.isRemoved()
            &&level.isLoaded(site.position)&&endpointPresent(level,site.position,endpoint);
        int after=live?endpoint.runtimeSignal():0;
        boolean settled=endpoint==null||endpoint.runtimeSignalsSettledZero();
        if(after==0&&site.notified==0&&settled&&!site.deferredUnloadedNotification)state.signals.remove(id,site);
    }
}
