package cn.blockforge.zhizi.membership;

import java.util.UUID;

/** Server thread only; snapshot is read-only and never triggers auto-claim. */
public interface ClaimService {
    MembershipSnapshot snapshot(UUID dispatcherId);
    Result bind(UUID actor, UUID dispatcherId, UUID endpointId, long expectedRevision);
    Result release(UUID actor, UUID dispatcherId, UUID endpointId, long expectedRevision);
    Result transfer(UUID actor, UUID oldDispatcher, UUID newDispatcher, UUID endpoint,
                    long expectedOldRevision, long expectedNewRevision);
    record Result(Code code, MembershipSnapshot snapshot) {}
    enum Code { OK, NOT_AUTHORIZED, REVISION_CONFLICT, UNLOADED, UNKNOWN, GRID_MISMATCH,
                CLAIM_CONFLICT, OWNER_MISMATCH, DUPLICATE_ID, LIMIT_EXCEEDED }
    // C2 resolves the server actor and rechecks both owners, identity, nodes and current Grid.
}
