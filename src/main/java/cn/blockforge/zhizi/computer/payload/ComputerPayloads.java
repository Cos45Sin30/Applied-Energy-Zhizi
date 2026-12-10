package cn.blockforge.zhizi.computer.payload;

import cn.blockforge.zhizi.computer.api.ComputerTypes.ResultCode;
import cn.blockforge.zhizi.computer.menu.ComputerMenu;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Bounded envelopes; execution replies are sent only after Post revalidates the live menu. */
public final class ComputerPayloads {
    private ComputerPayloads(){}
    public static final int MAX_COMMAND_BYTES=16384,MAX_PAGE_BYTES=24576,MAX_BODY_BYTES=16000;
    private static Consumer<Reply> clientReply=r->{};
    public static void installClientReply(Consumer<Reply> listener){clientReply=Objects.requireNonNull(listener);}
    public record Request(int containerId,UUID nonce,long view,long requestId,long expectedRevision,byte[] body) implements CustomPacketPayload {
        public Request{Objects.requireNonNull(nonce);if(containerId<0||view<0||requestId<0||expectedRevision<0||body.length>MAX_BODY_BYTES)throw new IllegalArgumentException("COMMAND_LIMIT");body=body.clone();}
        @Override public byte[] body(){return body.clone();}
        public static final Type<Request> TYPE=new Type<>(Identifier.parse("zhizi:computer_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,r)->{b.writeVarInt(r.containerId);b.writeUUID(r.nonce);b.writeLong(r.view);b.writeLong(r.requestId);b.writeLong(r.expectedRevision);b.writeByteArray(r.body);},b->{
            if(b.readableBytes()>MAX_COMMAND_BYTES)throw new IllegalArgumentException("COMMAND_LIMIT");var r=new Request(b.readVarInt(),b.readUUID(),b.readLong(),b.readLong(),b.readLong(),b.readByteArray(MAX_BODY_BYTES));if(b.isReadable())throw new IllegalArgumentException("COMMAND_TRAILING");return r;});
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record Reply(int containerId,UUID nonce,UUID registration,UUID instance,long view,long requestId,ResultCode code,byte[] body) implements CustomPacketPayload {
        public Reply{if(containerId<0||view<0||requestId<0||body.length>MAX_PAGE_BYTES)throw new IllegalArgumentException("REPLY_LIMIT");body=body.clone();}
        @Override public byte[] body(){return body.clone();}
        public static final Type<Reply> TYPE=new Type<>(Identifier.parse("zhizi:computer_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=StreamCodec.of((b,r)->{b.writeVarInt(r.containerId);b.writeUUID(r.nonce);b.writeUUID(r.registration);b.writeUUID(r.instance);b.writeLong(r.view);b.writeLong(r.requestId);b.writeEnum(r.code);b.writeByteArray(r.body);},b->{
            if(b.readableBytes()>MAX_PAGE_BYTES+128)throw new IllegalArgumentException("REPLY_LIMIT");var r=new Reply(b.readVarInt(),b.readUUID(),b.readUUID(),b.readUUID(),b.readLong(),b.readLong(),b.readEnum(ResultCode.class),b.readByteArray(MAX_PAGE_BYTES));if(b.isReadable())throw new IllegalArgumentException("REPLY_TRAILING");return r;});
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public static void send(Request request){net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(request);}
    public static void register(RegisterPayloadHandlersEvent event){var registrar=event.registrar("2");
        registrar.playToServer(Request.TYPE,Request.CODEC,(payload,context)->{
            if(context.player() instanceof ServerPlayer player&&player.containerMenu instanceof ComputerMenu menu)
                menu.submit(player,payload,reply->PacketDistributor.sendToPlayer(player,reply));
        });
        registrar.playToClient(Reply.TYPE,Reply.CODEC,(payload,context)->clientReply.accept(payload));
    }
}
