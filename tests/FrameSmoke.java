package nl.iziairco;
public final class FrameSmoke {
    static byte[] frame(boolean reduced, int flags) {
        byte[] b = new byte[42];
        int c = AirconFrame.crc16(b,19);
        b[19]=(byte)c;b[20]=(byte)(c>>>8);
        b[21]=(byte)0x81;b[22]=4;b[23]=17;b[24]=7;b[25]=44;
        if(!reduced){b[26]=(byte)140; b[30]=(byte)flags;}
        byte[] recv=java.util.Arrays.copyOfRange(b,21,40);
        c=AirconFrame.crc16(recv,recv.length);b[40]=(byte)c;b[41]=(byte)(c>>>8);
        return b;
    }
    public static void main(String[] args) {
        AirconFrame a=new AirconFrame(frame(false,3));
        if(!a.verifiedStatus || !Boolean.TRUE.equals(a.compressorRunning) || !Boolean.TRUE.equals(a.defrosting)) throw new AssertionError("normal");
        AirconFrame b=new AirconFrame(frame(true,0));
        if(!b.reducedStatus || b.compressorRunning!=null || b.defrosting!=null) throw new AssertionError("reduced");
        try { b.encodeQuietSegment(true,1); throw new AssertionError("unsafe query"); } catch(IllegalStateException expected){}
        byte[] bad=frame(false,3);bad[41]^=1;
        if(new AirconFrame(bad).verifiedStatus) throw new AssertionError("crc");
        AirconFrame demo=AirconFrame.demo(null,java.util.Collections.emptyMap());
        if(!demo.verifiedStatus || !demo.on || !Boolean.TRUE.equals(demo.compressorRunning)) throw new AssertionError("demo");
        AirconFrame off=AirconFrame.demo(demo,java.util.Collections.singletonMap(AirconFrame.Field.POWER,0));
        if(off.on || Boolean.TRUE.equals(off.compressorRunning)) throw new AssertionError("demo off");
        System.out.println("Frame smoke tests passed");
    }
}
