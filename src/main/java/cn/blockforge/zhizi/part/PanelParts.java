package cn.blockforge.zhizi.part;

import appeng.api.parts.PartModels;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Root calls register during the mod constructor, before PartModels is frozen. */
public final class PanelParts {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, "zhizi");
    public static final DeferredHolder<Item, PanelPartItem> DISPLAY = ITEMS.register("display_panel_part",
        () -> new PanelPartItem(new Item.Properties(), PanelPart.Kind.DISPLAY));
    public static final DeferredHolder<Item, PanelPartItem> DISPATCH = ITEMS.register("dispatch_panel_part",
        () -> new PanelPartItem(new Item.Properties(), PanelPart.Kind.DISPATCH));
    public static final DeferredHolder<Item, PanelPartItem> INTEGRATION = ITEMS.register("logic_integration_panel",
        () -> new PanelPartItem(new Item.Properties(), PanelPart.Kind.INTEGRATION));
    private static final ResourceLocation INTEGRATION_MODEL = ResourceLocation.fromNamespaceAndPath("zhizi", "part/logic_integration_panel");
    private static final ResourceLocation INTEGRATION_OFFLINE = ResourceLocation.fromNamespaceAndPath("zhizi", "part/logic_integration_panel_offline");
    private static final ResourceLocation DISPLAY_MODEL = ResourceLocation.fromNamespaceAndPath("zhizi", "part/display_panel");
    private static final ResourceLocation DISPATCH_MODEL = ResourceLocation.fromNamespaceAndPath("zhizi", "part/dispatch_panel");
    private static final ResourceLocation DISPLAY_OFFLINE_MODEL = ResourceLocation.fromNamespaceAndPath("zhizi", "part/display_panel_offline");
    public static final ResourceLocation LOGIC_OFFLINE = ResourceLocation.fromNamespaceAndPath("zhizi", "part/logic_interface_offline");
    private static final ResourceLocation DISPATCH_OFFLINE = ResourceLocation.fromNamespaceAndPath("zhizi", "part/dispatch_panel_offline");
    public static final ResourceLocation LOGIC_MODEL = ResourceLocation.fromNamespaceAndPath("zhizi","part/logic_interface");
    private PanelParts() {}
    public static ResourceLocation model(PanelPart.Kind kind) {
        return switch (kind) { case DISPLAY -> DISPLAY_MODEL; case DISPATCH -> DISPATCH_MODEL; case INTEGRATION -> INTEGRATION_MODEL; };
    }
    public static ResourceLocation model(PanelPart.Kind kind, boolean online) {
        return online ? model(kind) : switch (kind) { case DISPLAY -> DISPLAY_OFFLINE_MODEL; case DISPATCH -> DISPATCH_OFFLINE; case INTEGRATION -> INTEGRATION_OFFLINE; };
    }
    public static void register(IEventBus modEventBus) {
        PartModels.registerModels(DISPLAY_MODEL, DISPATCH_MODEL, DISPLAY_OFFLINE_MODEL, LOGIC_MODEL, LOGIC_OFFLINE, DISPATCH_OFFLINE, INTEGRATION_MODEL, INTEGRATION_OFFLINE);
        ITEMS.register(modEventBus);
    }
}
