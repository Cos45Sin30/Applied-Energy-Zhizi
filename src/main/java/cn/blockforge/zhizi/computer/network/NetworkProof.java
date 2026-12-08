package cn.blockforge.zhizi.computer.network;

import appeng.api.networking.IGrid;
import cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import java.util.Objects;
import java.util.UUID;

/** Ephemeral server-only evidence. Never serialize the grid, registration or proof. C1 mints/rechecks it. */
public record NetworkProof(ComputerId computerId, HostId hostId, UUID owner,
        UUID endpointRegistration, UUID hostRegistration, IGrid grid,
        long nodeEpoch, long topologyEpoch, long aclEpoch, long mountEpoch,
        long definitionEpoch, long serviceTick) {
    public NetworkProof {
        Objects.requireNonNull(computerId); Objects.requireNonNull(hostId); Objects.requireNonNull(owner);
        Objects.requireNonNull(endpointRegistration); Objects.requireNonNull(hostRegistration); Objects.requireNonNull(grid);
    }
}
