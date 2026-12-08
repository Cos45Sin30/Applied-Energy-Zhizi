package cn.blockforge.zhizi.membership;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Immutable query result. Offline/unknown entries retain their persistent ownership. */
public record MembershipSnapshot(UUID dispatcherId, long membershipRevision, List<Endpoint> ownedEndpoints) {
    public MembershipSnapshot { ownedEndpoints = List.copyOf(ownedEndpoints); }
    public enum Availability { ONLINE, OFFLINE, UNKNOWN, CONFLICT }
    public record Endpoint(UUID endpointId, UUID instanceId, Optional<UUID> ownerClaim,
                           Availability availability, String reason) {}
}
