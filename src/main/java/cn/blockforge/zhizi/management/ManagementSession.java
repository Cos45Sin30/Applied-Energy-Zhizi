package cn.blockforge.zhizi.management;

import java.util.Optional;
import java.util.UUID;

/** Server-issued authority; client fields must never create a trusted session. */
public record ManagementSession(UUID sessionId, int containerId, UUID playerId, Anchor anchor,
                                 Optional<UUID> selectedDispatcherId, long expiresAtTick) {
    public record Anchor(Kind kind, String dimension, int x, int y, int z, UUID instanceId, net.minecraft.core.Direction partSide) {
        public Anchor(Kind kind,String dimension,int x,int y,int z,UUID instanceId){this(kind,dimension,x,y,z,instanceId,null);}
    }
    public enum Kind { LOCAL_DISPATCHER, PANEL, PANEL_PART }
}
