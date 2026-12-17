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
    static byte[] quietFrame(boolean shifted, int value, int trailer) {
        byte[] b=new byte[50];
        b[18]=1; b[19]=(byte)255;b[20]=(byte)255;b[21]=(byte)255;b[22]=(byte)255;
        int c=AirconFrame.crc16(b,23);b[23]=(byte)c;b[24]=(byte)(c>>>8);
        b[25]=(byte)0x81;b[26]=4;b[27]=17;b[28]=7;b[29]=44;b[30]=(byte)140;b[34]=2;
        b[43]=1;b[44]=(byte)0xDD;b[45]=(byte)0x80;b[46]=(byte)value;b[47]=(byte)trailer;
        byte[] rx=java.util.Arrays.copyOfRange(b,shifted?23:25,shifted?46:48);
        c=AirconFrame.crc16(rx,rx.length);b[48]=(byte)c;b[49]=(byte)(c>>>8);
        return b;
    }
    public static void main(String[] args) {
        AirconFrame q=new AirconFrame(quietFrame(true,32,0));
        if(!Boolean.TRUE.equals(q.outdoorQuiet)||!q.quietTailOutsideCrc) throw new AssertionError("shifted silent on");
        if(!Boolean.FALSE.equals(new AirconFrame(quietFrame(true,0,0)).outdoorQuiet)) throw new AssertionError("shifted silent off");
        if(new AirconFrame(quietFrame(true,33,0)).outdoorQuiet!=null || new AirconFrame(quietFrame(true,32,1)).outdoorQuiet!=null) throw new AssertionError("invalid tail");
        AirconFrame standard=new AirconFrame(quietFrame(false,32,0));
        if(!Boolean.TRUE.equals(standard.outdoorQuiet)||standard.quietTailOutsideCrc) throw new AssertionError("standard silent");
        byte[] broken=quietFrame(true,32,0);broken[49]^=1;
        if(new AirconFrame(broken).outdoorQuiet!=null) throw new AssertionError("bad crc silent");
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
        AirconFrame autoOn=AirconFrame.demo(demo,java.util.Collections.singletonMap(AirconFrame.Field.ENTRUST,1));
        AirconFrame autoOff=AirconFrame.demo(autoOn,java.util.Collections.singletonMap(AirconFrame.Field.ENTRUST,0));
        if(!autoOn.matchesEntrust(1)||autoOn.matchesEntrust(0)) throw new AssertionError("3D Auto on");
        if(!autoOff.matchesEntrust(0)||autoOff.matchesEntrust(1)||autoOff.matchesEntrust(2)) throw new AssertionError("3D Auto off");
        if(b.matchesEntrust(0)||b.matchesEntrust(1)) throw new AssertionError("reduced entrust unknown");
        if(new AirconFrame(bad).matchesEntrust(0)) throw new AssertionError("bad CRC entrust");
        AirconFrame swing=AirconFrame.demo(autoOff,java.util.Collections.singletonMap(AirconFrame.Field.HORIZONTAL,0));
        if(swing.entrust!=null||swing.matchesEntrust(0)) throw new AssertionError("ambiguous swing remains unknown");
        // All horizontal logical IDs, including zero/Swing: synthetic receive
        // and both existing command encodings, not a physical module round-trip.
        for(int position=0;position<=7;position++) {
            java.util.Map<AirconFrame.Field,Integer> setting=java.util.Collections.singletonMap(AirconFrame.Field.HORIZONTAL,position);
            AirconFrame observed=AirconFrame.demo(autoOff,setting);
            if(!observed.verifiedStatus || observed.horizontal!=position || observed.vertical!=autoOff.vertical)
                throw new AssertionError("horizontal receive "+position);
            byte[] single=AirconFrame.encode(AirconFrame.Field.HORIZONTAL,position);
            byte[] full=autoOff.encodeFull(setting,autoOff.horizontal);
            int angle=Math.max(0,position-1), flags=position==0?3:2;
            if((single[11]&31)!=(16|angle)||(single[12]&3)!=flags
                ||(full[11]&31)!=(16|angle)||(full[12]&3)!=flags
                ||(full[36]&31)!=angle||(full[37]&3)!=(position==0?1:0))
                throw new AssertionError("horizontal encoding "+position);
        }
        System.out.println("Frame smoke tests passed (including horizontal positions 0–7 synthetic receive and command encoding)");
    }
}
