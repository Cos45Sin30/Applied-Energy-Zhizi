package cn.blockforge.zhizi.visual;

/** Display only; authorization never reads this transition. Mode4 is genuinely online. */
public final class NetworkVisualState {
    private long revision,started;
    private int mode;
    private long unlitSince = Long.MIN_VALUE;
    private double from,to;
    public long revision(){return revision;}
    public int mode(){return mode;}
    public long started(){return started;}
    public double from(){return from;}
    public double to(){return to;}
    public double intensity(double now){double t=Math.max(0,Math.min(1,(now-started)/20.0));return from+(to-from)*t;}
    public boolean update(int next,long time){
        if(next<0||next>4)throw new IllegalArgumentException("VISUAL_MODE");
        if (next == 4) {
            unlitSince = Long.MIN_VALUE;
        } else if (mode == 4 && next == 1) {
            if (unlitSince == Long.MIN_VALUE) unlitSince = time;
            if (time - unlitSince < 15) return false;
        }
        if(next==mode)return false;
        from=intensity(time);to=next==4?1:0;started=time;mode=next;revision++;return true;
    }
    public boolean accept(long nextRevision,int nextMode,long time,double previous,double next){
        if(nextRevision<revision||nextMode<0||nextMode>4||!Double.isFinite(previous)||!Double.isFinite(next)
            ||previous<0||previous>1||next<0||next>1)return false;
        revision=nextRevision;mode=nextMode;started=time;from=previous;to=next;return true;
    }
}
