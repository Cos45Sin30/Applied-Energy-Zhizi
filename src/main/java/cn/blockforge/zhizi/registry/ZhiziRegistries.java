package cn.blockforge.zhizi.registry;

import cn.blockforge.zhizi.Zhizi;
import cn.blockforge.zhizi.block.*;
import cn.blockforge.zhizi.blockentity.*;
import cn.blockforge.zhizi.item.*;
import cn.blockforge.zhizi.item.KnowledgeBookItem;
import cn.blockforge.zhizi.menu.DispatcherManagementMenu;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registration shells only; no cables, feature implementations or third-party internals. */
public final class ZhiziRegistries {
    private ZhiziRegistries() {}
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, Zhizi.MODID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, Zhizi.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Zhizi.MODID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Zhizi.MODID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Zhizi.MODID);
    public static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, Zhizi.MODID);

    public static final DeferredHolder<Block, DispatcherBlock> DISPATCHER = BLOCKS.register("dispatcher", () -> new DispatcherBlock(deviceProperties("dispatcher")));
    public static final DeferredHolder<Block, LogicInterfaceBlock> LOGIC_INTERFACE = BLOCKS.register("logic_interface", () -> new LogicInterfaceBlock(
        deviceProperties("logic_interface").isRedstoneConductor((state,level,pos)->false)));
    public static final DeferredHolder<Block, DispatchPanelBlock> DISPATCH_PANEL = BLOCKS.register("dispatch_panel", () -> new DispatchPanelBlock(deviceProperties("dispatch_panel")));
    public static final DeferredHolder<Item, BlockItem> DISPATCHER_ITEM = ITEMS.register("dispatcher",
        () -> new cn.blockforge.zhizi.item.DispatcherItem(DISPATCHER.get(), itemProperties("dispatcher").useBlockDescriptionPrefix()));
    public static final DeferredHolder<Item, cn.blockforge.zhizi.part.LogicInterfacePartItem> LOGIC_INTERFACE_ITEM = ITEMS.register("logic_interface", () -> new cn.blockforge.zhizi.part.LogicInterfacePartItem(itemProperties("logic_interface")));
    public static final DeferredHolder<Item, BlockItem> DISPATCH_PANEL_ITEM = ITEMS.register("dispatch_panel", () -> new BlockItem(DISPATCH_PANEL.get(), itemProperties("dispatch_panel").useBlockDescriptionPrefix()));
    public static final DeferredHolder<Item, LogicWrenchItem> LOGIC_WRENCH = ITEMS.register("logic_wrench", () -> new LogicWrenchItem(itemProperties("logic_wrench").stacksTo(1)));
    public static final DeferredHolder<Item, RecoveryTokenItem> RECOVERY_TOKEN = ITEMS.register("recovery_token", () -> new RecoveryTokenItem(itemProperties("recovery_token").stacksTo(1)));
    public static final DeferredHolder<Item, cn.blockforge.zhizi.memo.MemoNotebookItem> MEMO_NOTEBOOK =
        ITEMS.register("memo_notebook", cn.blockforge.zhizi.memo.MemoNotebookItem::new);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DispatcherBlockEntity>> DISPATCHER_BE = BLOCK_ENTITIES.register("dispatcher", () -> new BlockEntityType<>(DispatcherBlockEntity::new, DISPATCHER.get()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LogicInterfaceBlockEntity>> LOGIC_INTERFACE_BE = BLOCK_ENTITIES.register("logic_interface", () -> new BlockEntityType<>(LogicInterfaceBlockEntity::new, LOGIC_INTERFACE.get()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DispatchPanelBlockEntity>> DISPATCH_PANEL_BE = BLOCK_ENTITIES.register("dispatch_panel", () -> new BlockEntityType<>(DispatchPanelBlockEntity::new, DISPATCH_PANEL.get()));
    public static final DeferredHolder<Item, Item> DISPATCH_CARD = ITEMS.register("dispatch_card",
        () -> new cn.blockforge.zhizi.item.DispatchCardItem(itemProperties("dispatch_card").stacksTo(1)));
    public static final java.util.List<DeferredHolder<Item, KnowledgeBookItem>> KNOWLEDGE_BOOKS =
        KnowledgeBookItem.BOOKS.stream().map(book -> ITEMS.register(
            net.minecraft.resources.Identifier.parse(book.item()).getPath(), () -> new KnowledgeBookItem(book))).toList();
    public static final java.util.List<DeferredHolder<Item, BreakUpgradeItem>> BREAK_UPGRADES =
        java.util.stream.IntStream.rangeClosed(0, 5).mapToObj(level -> ITEMS.register(
            level == 0 ? "break_upgrade_silk" : "break_upgrade_mining_" + level, () -> new BreakUpgradeItem(level))).toList();
    public static final DeferredHolder<MenuType<?>, MenuType<cn.blockforge.zhizi.menu.SfmLabelMenu>> SFM_LABEL_MENU =
        MENUS.register("sfm_labels", () -> net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(cn.blockforge.zhizi.menu.SfmLabelMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<DispatcherManagementMenu>> MANAGEMENT_MENU = MENUS.register("dispatcher_management", () -> net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(DispatcherManagementMenu::new));
    // Computer B freeze: independent hosts, a shared BE/menu, and staged hardware. Old registrations stay intact.
    public static final java.util.Map<cn.blockforge.zhizi.computer.block.ComputerMachineKind, DeferredHolder<Block, cn.blockforge.zhizi.computer.block.ComputerMachineBlock>> COMPUTER_BLOCKS = registerComputerBlocks();
    public static final java.util.Map<cn.blockforge.zhizi.computer.block.ComputerMachineKind, DeferredHolder<Item, cn.blockforge.zhizi.computer.item.ComputerBlockItem>> COMPUTER_ITEMS = registerComputerItems();
    public static final java.util.Map<String, DeferredHolder<Item, cn.blockforge.zhizi.computer.item.ComputerHardwareItem>> COMPUTER_HARDWARE = registerComputerHardware();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<cn.blockforge.zhizi.computer.blockentity.ComputerDeviceBlockEntity>> COMPUTER_BE = BLOCK_ENTITIES.register("computer_device", () -> new BlockEntityType<>(
        cn.blockforge.zhizi.computer.blockentity.ComputerDeviceBlockEntity::new,
        COMPUTER_BLOCKS.values().stream().map(DeferredHolder::get).toArray(Block[]::new)));
    public static final DeferredHolder<MenuType<?>, MenuType<cn.blockforge.zhizi.computer.menu.ComputerMenu>> COMPUTER_MENU = MENUS.register("computer", () -> net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(cn.blockforge.zhizi.computer.menu.ComputerMenu::new));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<cn.blockforge.zhizi.computer.storage.VolumeReference>> COMPUTER_VOLUME = COMPONENTS.register("computer_volume", () -> DataComponentType.<cn.blockforge.zhizi.computer.storage.VolumeReference>builder()
        .persistent(cn.blockforge.zhizi.computer.storage.VolumeReference.CODEC)
        .networkSynchronized(cn.blockforge.zhizi.computer.storage.VolumeReference.STREAM_CODEC).build());
    // C1: add network codec/recovery component only after validating the authority/generation format.
    private static java.util.Map<cn.blockforge.zhizi.computer.block.ComputerMachineKind, DeferredHolder<Block, cn.blockforge.zhizi.computer.block.ComputerMachineBlock>> registerComputerBlocks() {
        var result = new java.util.LinkedHashMap<cn.blockforge.zhizi.computer.block.ComputerMachineKind, DeferredHolder<Block, cn.blockforge.zhizi.computer.block.ComputerMachineBlock>>();
        for (var kind : cn.blockforge.zhizi.computer.block.ComputerMachineKind.values())
            result.put(kind, BLOCKS.register(kind.id(), () -> new cn.blockforge.zhizi.computer.block.ComputerMachineBlock(deviceProperties(kind.id()), kind)));
        return java.util.Collections.unmodifiableMap(result);
    }
    private static java.util.Map<cn.blockforge.zhizi.computer.block.ComputerMachineKind, DeferredHolder<Item, cn.blockforge.zhizi.computer.item.ComputerBlockItem>> registerComputerItems() {
        var result = new java.util.LinkedHashMap<cn.blockforge.zhizi.computer.block.ComputerMachineKind, DeferredHolder<Item, cn.blockforge.zhizi.computer.item.ComputerBlockItem>>();
        COMPUTER_BLOCKS.forEach((kind, block) -> result.put(kind, ITEMS.register(kind.id(), () -> new cn.blockforge.zhizi.computer.item.ComputerBlockItem(block.get(), itemProperties(kind.id()).useBlockDescriptionPrefix().stacksTo(1), kind))));
        return java.util.Collections.unmodifiableMap(result);
    }
    private static java.util.Map<String, DeferredHolder<Item, cn.blockforge.zhizi.computer.item.ComputerHardwareItem>> registerComputerHardware() {
        var result = new java.util.LinkedHashMap<String, DeferredHolder<Item, cn.blockforge.zhizi.computer.item.ComputerHardwareItem>>();
        cn.blockforge.zhizi.computer.hardware.ComputerHardwareCatalog.DEFAULTS.forEach((id, profile) -> result.put(id, ITEMS.register(id,
            () -> new cn.blockforge.zhizi.computer.item.ComputerHardwareItem(itemProperties(id).stacksTo(1), profile.id(), profile.kind(), profile.stage()))));
        return java.util.Collections.unmodifiableMap(result);
    }
    // Component registration shell: C4 adds the audited record/owner codec, never resource data.
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN_TAB = TABS.register("main", () -> CreativeModeTab.builder()
        .title(Component.translatable("itemGroup.zhizi"))
        .icon(() -> new ItemStack(DISPATCHER_ITEM.get()))
        .displayItems((parameters, output) -> {
            output.accept(DISPATCHER_ITEM.get()); output.accept(LOGIC_INTERFACE_ITEM.get());
            output.accept(cn.blockforge.zhizi.part.PanelParts.DISPATCH.get()); output.accept(LOGIC_WRENCH.get());
            if (cn.blockforge.zhizi.compat.IntegrationItems.programmingAvailable())
                output.accept(cn.blockforge.zhizi.part.PanelParts.INTEGRATION.get());
            output.accept(cn.blockforge.zhizi.part.PanelParts.DISPLAY.get());
            BREAK_UPGRADES.forEach(upgrade -> output.accept(upgrade.get()));
            if (!cn.blockforge.zhizi.compat.IntegrationItems.knowledgeAvailable()) return;
            COMPUTER_ITEMS.forEach((kind,item) -> {
                if (kind != cn.blockforge.zhizi.computer.block.ComputerMachineKind.INTEGRATED_COMPUTER_NP
                    && kind != cn.blockforge.zhizi.computer.block.ComputerMachineKind.INTEGRATED_COMPUTER_BP
                    && kind != cn.blockforge.zhizi.computer.block.ComputerMachineKind.DISPLAY_PANEL) output.accept(item.get());
            });
            COMPUTER_HARDWARE.values().forEach(item -> output.accept(item.get()));
            KNOWLEDGE_BOOKS.forEach(item -> output.accept(item.get()));
        }).build());
    private static BlockBehaviour.Properties deviceProperties(String name) {
        return BlockBehaviour.Properties.of().strength(2.0F).setId(
            net.minecraft.resources.ResourceKey.create(Registries.BLOCK, net.minecraft.resources.Identifier.fromNamespaceAndPath(Zhizi.MODID, name)));
    }
    public static Item.Properties itemProperties(String name) {
        return new Item.Properties().setId(
            net.minecraft.resources.ResourceKey.create(Registries.ITEM, net.minecraft.resources.Identifier.fromNamespaceAndPath(Zhizi.MODID, name)));
    }
    public static void register(IEventBus bus) {
        BLOCKS.register(bus); ITEMS.register(bus); BLOCK_ENTITIES.register(bus);
        MENUS.register(bus); COMPONENTS.register(bus); TABS.register(bus);
    }
}
