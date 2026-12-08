package cn.blockforge.zhizi;

import appeng.api.AECapabilities;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/** Entry imported from mc_scaffold 20261203-0052; C1 attaches runtime services. */
@Mod(Zhizi.MODID)
public final class Zhizi {
    public static final String MODID = "zhizi";
    public Zhizi(IEventBus modEventBus) {
        cn.blockforge.zhizi.computer.runtime.ComputerWorldService.installAuthority(
            cn.blockforge.zhizi.computer.runtime.ComputerAuthority::new);
        ZhiziRegistries.register(modEventBus);
        cn.blockforge.zhizi.part.PanelParts.register(modEventBus);
        modEventBus.addListener(Zhizi::registerCapabilities);
        modEventBus.addListener(cn.blockforge.zhizi.network.ZhiziPayloads::register);
        modEventBus.addListener(cn.blockforge.zhizi.computer.payload.ComputerPayloads::register);
        modEventBus.addListener(cn.blockforge.zhizi.computer.payload.PublicComputerDefinitionsPayloads::register);
        modEventBus.addListener(cn.blockforge.zhizi.memo.MemoPackets::register);
        cn.blockforge.zhizi.memo.MemoBook.registerEvents();
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        // AE2 19.2.20 host capability context is Void. Per-side exposure belongs
        // to IInWorldGridNodeHost.getGridNode(Direction), not this provider.
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST,
            ZhiziRegistries.DISPATCHER_BE.get(), (blockEntity, context) -> blockEntity);
        event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK,
            ZhiziRegistries.DISPATCHER_BE.get(), (blockEntity, side) -> blockEntity.energyOutput(side));
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST,
            ZhiziRegistries.LOGIC_INTERFACE_BE.get(), (blockEntity, context) -> blockEntity);
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST,
            ZhiziRegistries.DISPATCH_PANEL_BE.get(), (blockEntity, context) -> blockEntity);
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST,
            ZhiziRegistries.COMPUTER_BE.get(), (blockEntity, context) -> blockEntity);
    }
}
