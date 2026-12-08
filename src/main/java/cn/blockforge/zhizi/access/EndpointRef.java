package cn.blockforge.zhizi.access;

import java.util.UUID;

/** Persistent references use UUIDs; positions and names are display data only. */
public sealed interface EndpointRef permits EndpointRef.Interface, EndpointRef.Me {
    enum Face { UP, DOWN, FRONT, BACK, LEFT, RIGHT, NORTH, N, S, E, W }

    /** A null face retains the legacy machine contact. Explicit faces follow machine orientation. */
    record Interface(UUID endpointId, Face face) implements EndpointRef {
        public Interface(UUID endpointId) { this(endpointId, null); }
    }
    /** Must be the executing dispatcher; only standard item/fluid ME storage. */
    record Me(UUID dispatcherId) implements EndpointRef {}
}
