package cn.blockforge.zhizi.memo;

import cn.blockforge.zhizi.Zhizi;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class MemoPackets {
    private static java.util.function.Consumer<CompoundTag> client = state -> {};

    private MemoPackets() {}

    public static void receiveWith(java.util.function.Consumer<CompoundTag> receiver) { client = receiver; }

    public record State(CompoundTag data) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Zhizi.MODID, "memo_state"));
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC =
            StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, State::data, State::new);
        public Type<State> type() { return TYPE; }
    }

    public record Edit(CompoundTag data) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = new Type<>(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Zhizi.MODID, "memo_edit"));
        static final StreamCodec<RegistryFriendlyByteBuf, Edit> CODEC =
            StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, Edit::data, Edit::new);
        public Type<Edit> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(State.TYPE, State.CODEC, (message, context) ->
            context.enqueueWork(() -> client.accept(message.data())));
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (message, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player)
                MemoBook.get(player.getServer()).edit(player, message.data());
        }));
    }
}
