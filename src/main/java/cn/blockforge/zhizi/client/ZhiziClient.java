package cn.blockforge.zhizi.client;

import cn.blockforge.zhizi.Zhizi;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;

/** Client-only registration shell; no client types are referenced from common entry/BE classes. */
@EventBusSubscriber(modid = Zhizi.MODID, value = Dist.CLIENT)
public final class ZhiziClient {
    private ZhiziClient() {}
    @net.neoforged.bus.api.SubscribeEvent
    public static void tooltipComponents(net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(cn.blockforge.zhizi.item.KnowledgeBookItem.SubjectBadge.class, KnowledgeBookBadge::new);
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void reloadComputerResources(net.neoforged.neoforge.client.event.AddClientReloadListenersEvent event) {
        event.addListener(net.minecraft.resources.Identifier.parse("zhizi:computer_motifs"), new net.minecraft.server.packs.resources.SimplePreparableReloadListener<Boolean>() {
            @Override protected Boolean prepare(net.minecraft.server.packs.resources.ResourceManager manager, net.minecraft.util.profiling.ProfilerFiller profiler) { return Boolean.TRUE; }
            @Override protected void apply(Boolean prepared, net.minecraft.server.packs.resources.ResourceManager manager, net.minecraft.util.profiling.ProfilerFiller profiler) {
                cn.blockforge.zhizi.client.computer.ComputerMotifCache.invalidateAll();
            }
        });
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void registerScreens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event){
        cn.blockforge.zhizi.memo.MemoPackets.receiveWith(cn.blockforge.zhizi.memo.MemoScreen::receive);
        event.register(cn.blockforge.zhizi.registry.ZhiziRegistries.SFM_LABEL_MENU.get(),
            cn.blockforge.zhizi.client.screen.SfmLabelScreen::new);
        event.register(cn.blockforge.zhizi.registry.ZhiziRegistries.MANAGEMENT_MENU.get(),
            cn.blockforge.zhizi.client.screen.DispatcherManagementScreen::new);
        cn.blockforge.zhizi.client.screen.DispatcherManagementScreen.installInbox();
        event.register(cn.blockforge.zhizi.registry.ZhiziRegistries.COMPUTER_MENU.get(),
            cn.blockforge.zhizi.client.computer.ComputerScreen::new);
        cn.blockforge.zhizi.client.computer.ComputerScreen.installInbox();
    }
}
