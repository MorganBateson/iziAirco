package nl.iziairco;
public final class TemperatureLimitsSmoke {
    static void check(boolean ok) { if(!ok) throw new AssertionError("Temperature limits"); }
    static void reject(double value,int direction) {
        try { TemperatureLimits.step(value,direction); }
        catch(IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid step");
    }
    public static void main(String[] args) {
        check(!TemperatureLimits.canStep(18,-1)); check(!TemperatureLimits.canStep(30,1));
        check(TemperatureLimits.canStep(18,1)); check(TemperatureLimits.canStep(30,-1));
        check(TemperatureLimits.step(29,1)==30); check(TemperatureLimits.step(19,-1)==18);
        check(TemperatureLimits.step(29.5,1)==30); check(TemperatureLimits.step(18.5,-1)==18);
        check(!TemperatureLimits.valid(17)); check(!TemperatureLimits.valid(31));
        reject(30,1); reject(18,-1); reject(Double.NaN,1); reject(22,0);
        for(int i=18;i<=30;i++) {
            check(TemperatureLimits.valid(i));
            if(i<30) check(TemperatureLimits.step(i,1)==i+1);
            if(i>18) check(TemperatureLimits.step(i,-1)==i-1);
        }
        System.out.println("Temperature limit smoke passed");
    }
}
