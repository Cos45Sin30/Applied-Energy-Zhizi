package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.menu.DispatcherManagementMenu;
import cn.blockforge.zhizi.network.ZhiziPayloads;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.server.level.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** MAIN-thread admission, post-BE world proof. One pending request/player, max256/server and64/level/tick.
 * A queued request never carries authority: current menu/session/anchor/ACL/CAS are checked at execution.
 * State belongs to this server's ManagementSavedData, not to static maps or a client-supplied anchor. */
@EventBusSubscriber(modid="zhizi")
public final class ManagementRequests {
    private ManagementRequests(){}
    static final class Pending {
        final WeakReference<ServerPlayer> player;
        final WeakReference<DispatcherManagementMenu> menu;
        final ServerLevel level;
        final ManagementRequest request;
        final Consumer<ManagementSnapshot> observer;
        final long admittedMillis=System.nanoTime()/1_000_000L;
        Pending(ServerPlayer player,DispatcherManagementMenu menu,ManagementRequest request,Consumer<ManagementSnapshot> observer){
            this.player=new WeakReference<>(player);this.menu=new WeakReference<>(menu);level=player.serverLevel();this.request=request;this.observer=observer;
        }
    }
    public static boolean submit(ServerPlayer player,DispatcherManagementMenu menu,ManagementRequest request,Consumer<ManagementSnapshot> observer){
        if(!player.serverLevel().getServer().isSameThread() || player.containerMenu!=menu || menu.serverService()==null || request==null)return false;
        request.encode(); // Direct Java callers observe the same total byte/collection/string boundary as wire callers.
        var data=ManagementSavedData.get(player.serverLevel());
        if(data.pendingRequests.containsKey(player.getUUID()) || data.pendingRequests.size()>=256)return false;
        if(!menu.serverService().reserve(request))return false;
        data.pendingRequests.put(player.getUUID(),new Pending(player,menu,request,observer));return true;
    }
    public static void cancel(ServerPlayer player,DispatcherManagementMenu menu){
        var data=ManagementSavedData.get(player.serverLevel());var pending=data.pendingRequests.get(player.getUUID());
        if(pending!=null && pending.menu.get()==menu)data.pendingRequests.remove(player.getUUID());
    }
    public static void queueSfmRefresh(ServerLevel level, DispatcherBlockEntity dispatcher) {
        ManagementSavedData.get(level).pendingSfmRefreshes.computeIfAbsent(level, unused -> new LinkedHashMap<>())
            .put(dispatcher.dispatcherId(), new WeakReference<>(dispatcher));
    }

    private static void refreshSfmRoutes(ServerLevel level, ManagementSavedData data) {
        var pending = data.pendingSfmRefreshes.get(level);
        if (pending == null) return;
        pending.values().removeIf(reference -> {
            var dispatcher = reference.get();
            return dispatcher == null || dispatcher.isRemoved() || !dispatcher.refreshSfmAfterLabelChange(level);
        });
        if (pending.isEmpty()) data.pendingSfmRefreshes.remove(level);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void afterLevel(LevelTickEvent.Post event){
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var data=ManagementSavedData.get(level);int processed=0;long now=System.nanoTime()/1_000_000L;
        // Cable parts acquire their current tick admission in LevelTickEvent.Post at HIGHEST.
        refreshSfmRoutes(level, data);
        for(var entry:List.copyOf(data.pendingRequests.entrySet())){
            var pending=entry.getValue();var player=pending.player.get();var menu=pending.menu.get();
            if(player==null || menu==null || player.containerMenu!=menu || player.serverLevel()!=pending.level || now-pending.admittedMillis>2000){
                data.pendingRequests.remove(entry.getKey(),pending);continue;
            }
            if(pending.level!=level || processed>=64)continue;
            // Remove before executing; never replay a mutating command after any late failure.
            if(!data.pendingRequests.remove(entry.getKey(),pending))continue;processed++;
            var service=menu.serverService();if(service==null)continue;
            var snapshot=service.handleAdmitted(pending.request);
            if(snapshot!=null){
                ZhiziPayloads.send(player,snapshot);
                if(pending.observer!=null)pending.observer.accept(snapshot);
            }
        }
    }
}
