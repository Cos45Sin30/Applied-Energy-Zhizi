package cn.blockforge.zhizi.network;

import cn.blockforge.zhizi.Zhizi;
import cn.blockforge.zhizi.management.*;
import cn.blockforge.zhizi.menu.DispatcherManagementMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** NeoForge's registrar default MAIN is intentional: handlers never move world work to NETWORK. */
public final class ZhiziPayloads {
    private ZhiziPayloads(){}
    public static final int MAX_COMMAND_BYTES=16384,MAX_SNAPSHOT_BYTES=24576,MAX_EDITS_PER_SECOND=10;
    public record RequestPayload(ManagementRequest request) implements CustomPacketPayload {
        public static final Type<RequestPayload> TYPE=new Type<>(Identifier.fromNamespaceAndPath(Zhizi.MODID,"management_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,RequestPayload> CODEC=StreamCodec.of(
            (buffer,value)->buffer.writeByteArray(value.request().encode()),buffer->{
                if(buffer.readableBytes()>MAX_COMMAND_BYTES+3)throw new IllegalArgumentException("COMMAND_LIMIT");
                byte[] bytes=buffer.readByteArray(MAX_COMMAND_BYTES);if(buffer.isReadable())throw new IllegalArgumentException("TRAILING_BYTES");
                return new RequestPayload(ManagementRequest.decode(bytes));});
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record SnapshotPayload(ManagementSnapshot snapshot) implements CustomPacketPayload {
        public static final Type<SnapshotPayload> TYPE=new Type<>(Identifier.fromNamespaceAndPath(Zhizi.MODID,"management_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf,SnapshotPayload> CODEC=StreamCodec.of(
            (buffer,value)->buffer.writeByteArray(value.snapshot().encode()),buffer->{
                if(buffer.readableBytes()>MAX_SNAPSHOT_BYTES+3)throw new IllegalArgumentException("SNAPSHOT_LIMIT");
                byte[] bytes=buffer.readByteArray(MAX_SNAPSHOT_BYTES);if(buffer.isReadable())throw new IllegalArgumentException("TRAILING_BYTES");
                return new SnapshotPayload(ManagementSnapshot.decode(bytes));});
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public static void register(RegisterPayloadHandlersEvent event){
        var registrar=event.registrar("1");
        SfmLabelPayloads.register(registrar);
        registrar.playToServer(RequestPayload.TYPE,RequestPayload.CODEC,(payload,context)->{
            if(context.player() instanceof ServerPlayer player && player.containerMenu instanceof DispatcherManagementMenu menu){
                menu.submit(player,payload.request());
            }
        });
        registrar.playToClient(SnapshotPayload.TYPE,SnapshotPayload.CODEC,(payload,context)->ManagementClientInbox.accept(payload.snapshot()));
    }
    public static void send(ServerPlayer player,ManagementSnapshot snapshot){PacketDistributor.sendToPlayer(player,new SnapshotPayload(snapshot));}
    /** C7 calls this only from its client screen; request is bounded before reaching the channel. */
    public static void request(ManagementRequest request){request.encode();net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new RequestPayload(request));}
}
