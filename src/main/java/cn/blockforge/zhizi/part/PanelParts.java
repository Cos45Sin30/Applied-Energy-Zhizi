package cn.blockforge.zhizi.part;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Item registrations for AE2 cable parts. */
public final class PanelParts {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, "zhizi");
    public static final DeferredHolder<Item, PanelPartItem> DISPLAY = ITEMS.register("display_panel_part",
        () -> new PanelPartItem(cn.blockforge.zhizi.registry.ZhiziRegistries.itemProperties("display_panel_part"), PanelPart.Kind.DISPLAY));
    public static final DeferredHolder<Item, PanelPartItem> DISPATCH = ITEMS.register("dispatch_panel_part",
        () -> new PanelPartItem(cn.blockforge.zhizi.registry.ZhiziRegistries.itemProperties("dispatch_panel_part"), PanelPart.Kind.DISPATCH));
    public static final DeferredHolder<Item, PanelPartItem> INTEGRATION = ITEMS.register("logic_integration_panel",
        () -> new PanelPartItem(cn.blockforge.zhizi.registry.ZhiziRegistries.itemProperties("logic_integration_panel"), PanelPart.Kind.INTEGRATION));
    private PanelParts() {}

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
