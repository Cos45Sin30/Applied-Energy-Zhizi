package cn.blockforge.zhizi.management;

import java.util.List;
import java.util.Optional;

public record EditResult(Code code, long programRevision, long membershipRevision, long configRevision,
                         List<String> diagnostics, Optional<DevicePage> freshSnapshot) {
    public EditResult { diagnostics = List.copyOf(diagnostics); }
    public enum Code { OK, NOT_AUTHORIZED, INVALID_SESSION, INVALID_ANCHOR, OUT_OF_RANGE,
        REVISION_CONFLICT, GRID_MISMATCH, OFFLINE, UNLOADED, UNKNOWN, INVALID_COMMAND,
        PAYLOAD_LIMIT, RATE_LIMIT, VALIDATION_ERROR, CLAIM_CONFLICT }
}
