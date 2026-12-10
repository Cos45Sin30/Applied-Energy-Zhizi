package cn.blockforge.zhizi.menu;

import appeng.api.parts.IPartHost;
import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import cn.blockforge.zhizi.compat.sfm.SfmLabels;
import cn.blockforge.zhizi.network.SfmLabelPayloads;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

public final class SfmLabelMenu extends AbstractContainerMenu {
    private final LogicEndpoint endpoint;
    private final UUID session;
    private List<String> labels;
    private long nextEditTick;

    public SfmLabelMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        super(ZhiziRegistries.SFM_LABEL_MENU.get(), id);
        endpoint = null;
        session = buffer.readUUID();
        labels = SfmLabelPayloads.LABELS.decode(buffer);
    }

    private SfmLabelMenu(int id, LogicEndpoint endpoint, UUID session, List<String> labels) {
        super(ZhiziRegistries.SFM_LABEL_MENU.get(), id);
        this.endpoint = endpoint;
        this.session = session;
        this.labels = labels;
    }

    public static void open(ServerPlayer player, LogicEndpoint endpoint) {
        if (!valid(player, endpoint)) return;
        var session = UUID.randomUUID();
        var labels = labels(endpoint);
        player.openMenu(new SimpleMenuProvider((id, inventory, actor) -> new SfmLabelMenu(id, endpoint, session, labels),
            Component.translatable("gui.zhizi.c7.sfm.labels")), buffer -> {
                buffer.writeUUID(session);
                SfmLabelPayloads.LABELS.encode(buffer, labels);
            });
    }

    public UUID session() { return session; }
    public List<String> labels() { return labels; }
    private static List<String> labels(LogicEndpoint endpoint) { return endpoint.logic().sfmLabels().stream().sorted().toList(); }

    public void edit(ServerPlayer player, UUID session, String label, boolean remove) {
        if (!this.session.equals(session) || !stillValid(player) || player.level().getGameTime() < nextEditTick) return;
        nextEditTick = player.level().getGameTime() + 2;
        try {
            endpoint.logic().editSfmLabel(label, remove);
            SfmLabels.refreshEndpoint(player, endpoint);
        }
        catch (IllegalArgumentException invalid) {
            cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(player, Component.translatable("message.zhizi.sfm_label_invalid"), true);
        }
        labels = labels(endpoint);
        SfmLabelPayloads.sync(player, this);
    }

    public void accept(UUID session, List<String> values) {
        if (endpoint == null && this.session.equals(session)) labels = List.copyOf(values);
    }

    private static boolean valid(Player player, LogicEndpoint endpoint) {
        if (!(player instanceof ServerPlayer server) || !SfmLabels.available() || endpoint == null || endpoint.isRemoved()
            || endpoint.getLevel() != player.level() || !player.isAlive() || player.isSpectator()
            || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(endpoint.getBlockPos())) > 64
            || !server.level().isLoaded(endpoint.getBlockPos()) || !SfmLabels.canEdit(server, endpoint)) return false;
        var live = server.level().getBlockEntity(endpoint.getBlockPos());
        if (live == endpoint) return true;
        return live instanceof IPartHost host && java.util.Arrays.stream(net.minecraft.core.Direction.values())
            .anyMatch(side -> host.getPart(side) == endpoint);
    }

    @Override public boolean stillValid(Player player) { return endpoint == null || valid(player, endpoint); }
    @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }
}
