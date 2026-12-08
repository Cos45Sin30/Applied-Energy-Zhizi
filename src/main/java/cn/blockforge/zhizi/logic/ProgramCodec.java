package cn.blockforge.zhizi.logic;

/** C3 owns bounded schema encoding; no silently discarded unknown schema or unbounded allocation. */
public interface ProgramCodec {
    byte[] encode(Program program);
    Decoded decode(byte[] bytes);
    record Decoded(EvalResult<Program> result, byte[] originalBytes, boolean migrated) {
        public Decoded(EvalResult<Program> result, byte[] originalBytes) { this(result, originalBytes, false); }
        public Decoded { originalBytes = originalBytes.clone(); }
        @Override public byte[] originalBytes() { return originalBytes.clone(); }
        /** Failed/future data has no executable Program and is always disabled. */
        public boolean enabled() {
            return result instanceof EvalResult.Known<?> known && known.value() instanceof Program program
                && program.schemaVersion() == Program.SCHEMA_VERSION && program.enabled();
        }
    }
}
