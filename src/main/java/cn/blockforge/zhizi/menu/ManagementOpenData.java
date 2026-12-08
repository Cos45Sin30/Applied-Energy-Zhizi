package cn.blockforge.zhizi.menu;

import cn.blockforge.zhizi.management.ManagementSession;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;

/** Opening wire is display-only. The server never reads this back as authority. */
public record ManagementOpenData(int containerId,UUID sessionId,ManagementSession.Anchor anchor, boolean programmer) {
    public ManagementOpenData(int containerId, UUID sessionId, ManagementSession.Anchor anchor) { this(containerId, sessionId, anchor, false); }
    public void write(RegistryFriendlyByteBuf buffer){
        buffer.writeUUID(sessionId);buffer.writeVarInt(anchor.kind().ordinal());buffer.writeUtf(anchor.dimension(),256);
        buffer.writeInt(anchor.x());buffer.writeInt(anchor.y());buffer.writeInt(anchor.z());buffer.writeUUID(anchor.instanceId());
        if(anchor.kind()==ManagementSession.Kind.PANEL_PART){if(anchor.partSide()==null)throw new IllegalArgumentException("PART_SIDE");buffer.writeEnum(anchor.partSide());}
        buffer.writeBoolean(programmer);
    }
    public static ManagementOpenData read(int container,RegistryFriendlyByteBuf buffer){
        if(buffer.readableBytes()>1024)throw new IllegalArgumentException("OPEN_LIMIT");
        UUID session=buffer.readUUID();int kind=buffer.readVarInt();if(kind<0||kind>=ManagementSession.Kind.values().length)throw new IllegalArgumentException("ANCHOR_KIND");
        String dimension=buffer.readUtf(256);int x=buffer.readInt(),y=buffer.readInt(),z=buffer.readInt();UUID instance=buffer.readUUID();
        var partSide=ManagementSession.Kind.values()[kind]==ManagementSession.Kind.PANEL_PART?buffer.readEnum(net.minecraft.core.Direction.class):null;
        boolean programmer = buffer.isReadable() && buffer.readBoolean();
        if(buffer.isReadable())throw new IllegalArgumentException("OPEN_TRAILING_BYTES");
        if(Math.abs((long)x)>30000000||Math.abs((long)z)>30000000||y< -2048||y>2047 || !dimension.matches("[a-z0-9_.-]+:[a-z0-9/._-]+"))throw new IllegalArgumentException("ANCHOR");
        return new ManagementOpenData(container,session,new ManagementSession.Anchor(ManagementSession.Kind.values()[kind],dimension,x,y,z,instance,partSide), programmer);
    }
}
