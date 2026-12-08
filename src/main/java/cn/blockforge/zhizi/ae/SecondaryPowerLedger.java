package cn.blockforge.zhizi.ae;

/** Pure raw-AE arithmetic. Its sole persistent owner is AEPowerLedger, never a BE balance. */
public final class SecondaryPowerLedger {
    public static final double CAPACITY = 1024;
    public static final double PER_TICK = 128;
    private double extracted, accepted, refunded;
    public double extracted() { return extracted; }
    public double accepted() { return accepted; }
    public double refunded() { return refunded; }
    public double pending() { return Math.max(0, extracted - accepted - refunded); }
    public double capacityRemaining() { return Math.max(0, CAPACITY - pending()); }
    public void extracted(double actual) {
        finite(actual);
        if (actual > capacityRemaining()) throw new IllegalArgumentException("AE_CAPACITY_EXCEEDED");
        extracted += actual;
    }
    public void accepted(double actual) { checkSpend(actual); accepted += actual; }
    public void refunded(double actual) { checkSpend(actual); refunded += actual; }
    private void checkSpend(double amount) {
        finite(amount);
        if (amount > pending()) throw new IllegalArgumentException("AE_RECEIPT_OVERDRAW");
    }
    public static void finite(double value) {
        if (!Double.isFinite(value) || value < 0) throw new IllegalArgumentException("AE_RECEIPT_INVALID");
    }
    public static double rejection(double offered, double rejected) {
        finite(offered); finite(rejected);
        if (rejected > offered) throw new IllegalArgumentException("AE_REJECTION_INVALID");
        return offered - rejected;
    }
    public void restore(double extracted, double accepted, double refunded) {
        finite(extracted); finite(accepted); finite(refunded);
        double tolerance=1e-8*Math.max(1,extracted);
        if (accepted + refunded > extracted+tolerance || extracted - accepted - refunded > CAPACITY+tolerance)
            throw new IllegalArgumentException("AE_LEDGER_INVALID");
        this.extracted = extracted; this.accepted = accepted; this.refunded = refunded;
    }
}
