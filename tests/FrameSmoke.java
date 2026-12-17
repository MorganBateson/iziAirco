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
    static AirconFrame modeFrame(int model,int mode,boolean on,boolean reduced,boolean invalid) {
        byte[] raw=frame(reduced,0);
        raw[21]=(byte)(0x80|model);
        raw[23]=(byte)(mode|(on?1:0));
        int crc=AirconFrame.crc16(java.util.Arrays.copyOfRange(raw,21,40),19);
        raw[40]=(byte)crc;raw[41]=(byte)(crc>>>8);
        if(invalid)raw[41]^=1;
        return new AirconFrame(raw);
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
        // IZ-085: independent receive fixture, capability isolation and explicit protocol encoding.
        AirconFrame fanOnly=modeFrame(1,0x0C,true,false,false);
        AirconFrame heat=modeFrame(1,0x10,true,false,false);
        if(!fanOnly.verifiedStatus || fanOnly.mode!=AirconFrame.FAN_ONLY || fanOnly.fan!=heat.fan)
            throw new AssertionError("Fan-only mode is not fan speed");
        boolean seen=fanOnly.fanOnlySeenAfter(false);
        if(!seen || !heat.fanOnlySeenAfter(seen) || heat.fanOnlySeenAfter(false)
                || !heat.canWriteFanOnly(seen) || heat.canWriteFanOnly(false))
            throw new AssertionError("per-client observed mode gate");
        for(AirconFrame unsupported : new AirconFrame[]{modeFrame(2,0x0C,true,false,false),
                modeFrame(1,0x0C,true,true,false),modeFrame(1,0x0C,true,false,true)}) {
            if(unsupported.fanOnlySeenAfter(false) || unsupported.fanOnlySeenAfter(true)
                    || unsupported.canWriteFanOnly(true)) throw new AssertionError("unsupported Fan-only");
        }
        AirconFrame offFan=modeFrame(1,0x0C,false,false,false);
        if(offFan.fanOnlySeenAfter(false) || offFan.canWriteFanOnly(true))
            throw new AssertionError("off unit cannot establish or use Fan-only capability");
        AirconFrame unknown=modeFrame(1,0x14,true,false,false);
        if(unknown.mode==AirconFrame.FAN_ONLY || unknown.fanOnlySeenAfter(false))
            throw new AssertionError("unknown mode not Fan-only");
        byte[] fanCommand=AirconFrame.encode(AirconFrame.Field.MODE,AirconFrame.FAN_ONLY);
        byte[] fanFull=heat.encodeFull(AirconFrame.Field.MODE,AirconFrame.FAN_ONLY);
        if((fanCommand[2]&0x3C)!=0x2C || (fanFull[2]&0x3C)!=0x2C || (fanFull[27]&0x3C)!=0x0C)
            throw new AssertionError("Fan-only set-bit and receive code");
        byte[] heatCommand=fanOnly.encodeFull(AirconFrame.Field.MODE,AirconFrame.HEAT);
        if((heatCommand[2]&0x3C)!=0x30 || (heatCommand[27]&0x3C)!=0x10)
            throw new AssertionError("return to heat");
        System.out.println("Fan-only mode PASS: verified 0x0C, group-1 observation gate, unsupported/invalid/reduced/off isolation, single/full write and return to heat");
        System.out.println("Frame smoke tests passed (including horizontal positions 0–7 synthetic receive and command encoding)");
    }
}
