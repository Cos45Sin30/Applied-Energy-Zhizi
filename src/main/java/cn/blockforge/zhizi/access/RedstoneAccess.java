package cn.blockforge.zhizi.access;

import cn.blockforge.zhizi.logic.EvalResult;
import java.util.UUID;

/** C5 reads world signals and maintains a checked, expiring output lease. */
public interface RedstoneAccess {
    EvalResult<Integer> read(UUID interfaceId);
    void setLease(UUID interfaceId, UUID ruleId, int level, long expiresAtGameTime);
    void clearLease(UUID interfaceId, String reason);
    // Never persist an active output across reload before claim/node/Grid validation.
}
