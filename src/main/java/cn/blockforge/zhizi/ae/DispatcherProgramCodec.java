package cn.blockforge.zhizi.ae;

import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.logic.*;
import cn.blockforge.zhizi.runtime.DispatcherRuntime;

/** Older primary inventory programs load disabled until an explicit publish. */
public final class DispatcherProgramCodec implements ProgramCodec {
    private final JsonProgramCodec delegate;

    public DispatcherProgramCodec(JsonProgramCodec delegate) {
        this.delegate = delegate;
    }

    private static boolean usesMainStorage(Program program) {
        return DispatcherRuntime.references(program).stream().anyMatch(ref -> ref instanceof EndpointRef.Me)
            || program.workspace().ports().keySet().stream().anyMatch(cell -> DispatchWorkspace.MAIN_NETWORK.equals(cell.face()));
    }

    @Override public byte[] encode(Program program) {
        return delegate.encode(program, usesMainStorage(program), true);
    }

    @Override public Decoded decode(byte[] bytes) {
        return delegate.decode(bytes, DispatcherProgramCodec::usesMainStorage, true);
    }
}
