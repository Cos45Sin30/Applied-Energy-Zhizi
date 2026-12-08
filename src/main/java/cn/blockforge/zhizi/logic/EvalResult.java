package cn.blockforge.zhizi.logic;

/** C3 must preserve Known/Unavailable/Error through NOT, short-circuiting and reads. */
public sealed interface EvalResult<T> permits EvalResult.Known, EvalResult.Unavailable, EvalResult.Error {
    record Known<T>(T value) implements EvalResult<T> {}
    record Unavailable<T>(String reason) implements EvalResult<T> {}
    record Error<T>(String path, String code) implements EvalResult<T> {}
}
