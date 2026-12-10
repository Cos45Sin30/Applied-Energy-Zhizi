package cn.blockforge.zhizi.computer.payload;

import cn.blockforge.zhizi.computer.core.ComputerDefinitions;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Public recipe definition transport; no menu or inventory permissions are conferred. */
@EventBusSubscriber(modid="zhizi")
public final class PublicComputerDefinitionsPayloads {
    private PublicComputerDefinitionsPayloads() { }
    private static Consumer<Page> receiver=p->{};
    public static void receiveWith(Consumer<Page> next){receiver=Objects.requireNonNull(next);}
    public static void request(long epoch){net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new Request(epoch));}
    public record Request(long epoch) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(Identifier.parse("zhizi:public_definitions_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((b,p)->b.writeLong(p.epoch()),b->{long epoch=b.readLong();if(epoch< -1||b.readableBytes()!=0)throw new IllegalArgumentException("PUBLIC_REQUEST");return new Request(epoch);});
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record Page(UUID generation,long epoch,int index,int count,byte[] body) implements CustomPacketPayload {
        public Page { if(epoch<0||count<1||count>PublicComputerDefinitionView.MAX_PAGES||index<0||index>=count||body.length>PublicComputerDefinitionView.PAGE_BYTES)throw new IllegalArgumentException("PUBLIC_PAGE");body=body.clone(); }
        @Override public byte[] body(){return body.clone();}
        public static final Type<Page> TYPE=new Type<>(Identifier.parse("zhizi:public_definitions_page"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Page> CODEC=StreamCodec.of((b,p)->{b.writeUUID(p.generation);b.writeLong(p.epoch);b.writeVarInt(p.index);b.writeVarInt(p.count);b.writeByteArray(p.body);},b->{var p=new Page(b.readUUID(),b.readLong(),b.readVarInt(),b.readVarInt(),b.readByteArray(PublicComputerDefinitionView.PAGE_BYTES));if(b.readableBytes()!=0)throw new IllegalArgumentException("PUBLIC_TRAILING");return p;});
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    private static final Map<UUID,Long> last=new HashMap<>();
    private static final LinkedHashMap<UUID,Pending> pending=new LinkedHashMap<>();
    private static long cachedEpoch=Long.MIN_VALUE;private static List<byte[]> cached=List.of();
    private static final class Pending {final UUID generation=UUID.randomUUID();final ServerPlayer player;final long epoch;final List<byte[]> pages;int index;Pending(ServerPlayer p,long e,List<byte[]> pages){player=p;epoch=e;this.pages=pages;}}
    public static void register(RegisterPayloadHandlersEvent event){
        var r=event.registrar("1");r.playToServer(Request.TYPE,Request.CODEC,(payload,context)->{
            if(!(context.player() instanceof ServerPlayer player)||!player.isAlive())return;
            long now=System.nanoTime();Long prior=last.get(player.getUUID());if(prior!=null&&now-prior<2_000_000_000L)return;
            if(last.size()>=1024&&!last.containsKey(player.getUUID())||pending.size()>=64&&!pending.containsKey(player.getUUID()))return;
            last.put(player.getUUID(),now);var defs=ComputerDefinitions.current();if(payload.epoch()==defs.epoch())return;
            if(cachedEpoch!=defs.epoch()){cached=PublicComputerDefinitionView.pages(defs);cachedEpoch=defs.epoch();}
            pending.put(player.getUUID(),new Pending(player,defs.epoch(),cached));
        });
        r.playToClient(Page.TYPE,Page.CODEC,(payload,context)->receiver.accept(payload));
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        int sent=0;var it=pending.entrySet().iterator();while(it.hasNext()&&sent<8){var p=it.next().getValue();
            if(p.player.level().getServer()!=event.getServer()||event.getServer().getPlayerList().getPlayer(p.player.getUUID())!=p.player||p.epoch!=ComputerDefinitions.current().epoch()){it.remove();continue;}
            for(int local=0;local<2&&p.index<p.pages.size()&&sent<8;local++,sent++){PacketDistributor.sendToPlayer(p.player,new Page(p.generation,p.epoch,p.index,p.pages.size(),p.pages.get(p.index)));p.index++;}
            if(p.index>=p.pages.size())it.remove();
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event){last.remove(event.getEntity().getUUID());pending.remove(event.getEntity().getUUID());}
}
