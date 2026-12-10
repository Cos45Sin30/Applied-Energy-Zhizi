package cn.blockforge.zhizi.network;

import cn.blockforge.zhizi.menu.SfmLabelMenu;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class SfmLabelPayloads {
    public static final StreamCodec<io.netty.buffer.ByteBuf, List<String>> LABELS =
        ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list(128));

    private SfmLabelPayloads() {}

    public record Edit(int container, UUID session, String label, boolean remove) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>(Identifier.parse("zhizi:sfm_label_edit"));
        static final StreamCodec<RegistryFriendlyByteBuf, Edit> CODEC = StreamCodec.of((out, value) -> {
            out.writeVarInt(value.container);
            out.writeUUID(value.session);
            out.writeUtf(value.label, 64);
            out.writeBoolean(value.remove);
        }, in -> new Edit(in.readVarInt(), in.readUUID(), in.readUtf(64), in.readBoolean()));
        @Override public Type<Edit> type() { return TYPE; }
    }

    private record Sync(int container, UUID session, List<String> values) implements CustomPacketPayload {
        static final Type<Sync> TYPE = new Type<>(Identifier.parse("zhizi:sfm_label_sync"));
        static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC = StreamCodec.of((out, value) -> {
            out.writeVarInt(value.container);
            out.writeUUID(value.session);
            LABELS.encode(out, value.values);
        }, in -> new Sync(in.readVarInt(), in.readUUID(), LABELS.decode(in)));
        @Override public Type<Sync> type() { return TYPE; }
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (value, context) -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof SfmLabelMenu menu
                && menu.containerId == value.container) menu.edit(player, value.session, value.label, value.remove);
        });
        registrar.playToClient(Sync.TYPE, Sync.CODEC, (value, context) -> {
            if (context.player().containerMenu instanceof SfmLabelMenu menu && menu.containerId == value.container)
                menu.accept(value.session, value.values);
        });
    }

    public static void edit(SfmLabelMenu menu, String label, boolean remove) {
        net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new Edit(menu.containerId, menu.session(), label, remove));
    }

    public static void sync(ServerPlayer player, SfmLabelMenu menu) {
        PacketDistributor.sendToPlayer(player, new Sync(menu.containerId, menu.session(), menu.labels()));
    }
}
