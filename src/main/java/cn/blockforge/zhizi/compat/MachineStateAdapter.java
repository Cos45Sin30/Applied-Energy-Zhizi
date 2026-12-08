package cn.blockforge.zhizi.compat;

import cn.blockforge.zhizi.logic.EvalResult;
import java.util.UUID;

/** Optional adapters are loaded by explicit presence checks; common code imports no Mek/IF types. */
public interface MachineStateAdapter {
    String id();
    EvalResult<Boolean> processing(UUID endpointId);
    // No adapter means Unavailable(UNKNOWN); Chemical is explicitly UNSUPPORTED_CHEMICAL.
}
