package nl.iziairco;

import java.util.Arrays;

final class AirconFrame {
    static final int COOL = 8, HEAT = 16, DRY = 4, FAN_ONLY = 12;
    private static final int[] FAN_CODES = {7, 0, 1, 2, 6};
    enum Field { POWER, MODE, TEMPERATURE, FAN, VERTICAL, HORIZONTAL, ENTRUST, SILENT }

    private final byte[] state;
    final int model;
    final boolean on;
    final int mode;
    final double setpoint;
    final int fan;
    final int vertical, horizontal;
    final int indoor;
    final int outdoor;
    final Boolean entrust;
    final Boolean outdoorQuiet;
    final boolean quietTailOutsideCrc;
    final String serviceDiagnostic;
    final Integer energyQuarters;
    final boolean verifiedStatus, reducedStatus;
    final Boolean compressorRunning, defrosting;
    final Integer faultCode;
    final Double compressorHz, operatingAmps;
    final boolean daikin;
    final double indoorC, outdoorC;
    final boolean fanSupported, temperatureSupported;

    // Neutral display state for a verified Daikin response, not a synthetic WF-RAC frame.
    AirconFrame(boolean on,int mode,double setpoint,int fan,double indoorC,double outdoorC,Double hz,boolean fanSupported,boolean temperatureSupported) {
        state=null; model=0; this.on=on; this.mode=mode; this.setpoint=setpoint; this.fan=fan;
        vertical=horizontal=indoor=outdoor=-1; entrust=outdoorQuiet=compressorRunning=defrosting=null;
        quietTailOutsideCrc=false; serviceDiagnostic="Daikin local status"; energyQuarters=faultCode=null;
        verifiedStatus=true; reducedStatus=false; compressorHz=hz; operatingAmps=null;
        daikin=true; this.indoorC=indoorC; this.outdoorC=outdoorC; this.fanSupported=fanSupported; this.temperatureSupported=temperatureSupported;
    }

    AirconFrame(byte[] frame) {
        daikin=false; indoorC=outdoorC=Double.NaN; fanSupported=temperatureSupported=true;
        if (frame.length < 42) throw new IllegalArgumentException("Onvolledig aircobericht");
        int receive = 21 + u(frame[18]) * 4;
        if (receive + 21 > frame.length) throw new IllegalArgumentException("Ongeldig aircobericht");
        int segments = u(frame[receive + 18]);
        if (receive + 21 + segments * 4 != frame.length) {
            throw new IllegalArgumentException("Ongeldige lengte van aircobericht");
        }
        state = Arrays.copyOfRange(frame, receive, receive + 18);
        model = state[0] & 127;
        on = (frame[receive + 2] & 3) == 1;
        mode = frame[receive + 2] & 60;
        setpoint = (frame[receive + 4] & 127) / 2.0;
        int code = frame[receive + 3] & 15;
        int speed = -1;
        for (int i = 0; i < FAN_CODES.length; i++) {
            if (FAN_CODES[i] == code) speed = i;
        }
        fan = speed;
        int upDown = state[3] & 0xF0;
        vertical = (state[2] & 0xC0) == 0x40 ? 0 : upDown <= 0x30 ? upDown / 16 + 1 : -1;
        int leftRight = state[11] & 0x1F;
        horizontal = (state[12] & 3) == 1 ? 0 : leftRight <= 6 ? leftRight + 1 : -1;
        int flags = state[12] & 0x0C;
        int checkedThrough = checkedReceiveEnd(frame, receive);
        verifiedStatus = checkedThrough != 0 && model > 0 && setpoint >= 10 && setpoint <= 35;
        boolean reduced = true;
        for (int index : new int[]{5,8,9,10,11,12,15}) if (state[index] != 0) reduced = false;
        reducedStatus = reduced;
        compressorRunning = verifiedStatus && !reduced ? (state[9] & 2) != 0 : null;
        defrosting = verifiedStatus && !reduced ? (state[9] & 1) != 0 : null;
        faultCode = verifiedStatus && !reduced ? u(state[6]) : null;
        entrust = !reducedStatus && u(state[12]) != 1 && (flags == 0 || flags == 4) && verifiedStatus
            ? Boolean.valueOf(flags == 4) : null;
        int inside = u(frame[receive + 5]);
        int outside = -1;
        Boolean quiet = null;
        Integer energy = null;
        boolean energyConflict = false;
        Double hz = null, amps = null;
        boolean ambiguousQuiet = false;
        boolean quietTail = false;
        StringBuilder service = new StringBuilder();
        for (int i = receive + 19; i < receive + 19 + 4 * segments; i += 4) {
            if (i + 3 < frame.length - 2) {
                if (service.length() > 0) service.append(' ');
                service.append(String.format(java.util.Locale.ROOT,"%02X/%02X/%02X/%02X",u(frame[i]),u(frame[i+1]),u(frame[i+2]),u(frame[i+3])));
            }
            if (u(frame[i]) == 0xDD && (i + 3 < checkedThrough || (receive == 25 && checkedThrough == frame.length - 4 && i + 2 == checkedThrough && i + 3 == frame.length - 3)) && u(frame[i + 1]) == 0x80
                    && (u(frame[i + 2]) == 0 || u(frame[i + 2]) == 0x20) && frame[i + 3] == 0) {
                // Documented bridge receive CRC starts two bytes early. Strict DD selector/value/trailer only.
                quietTail |= i + 3 >= checkedThrough;
                boolean candidate = frame[i + 2] != 0;
                ambiguousQuiet |= quiet != null && quiet != candidate;
                quiet = candidate;
            }
            if (i + 3 < checkedThrough && u(frame[i]) == 0x94 && u(frame[i + 1]) == 0x10) {
                int count = u(frame[i + 2]) | (u(frame[i + 3]) << 8);
                if (count != 65535) {
                    energyConflict |= energy != null && energy != count;
                    energy = count;
                }
            }
            if (verifiedStatus && !reducedStatus && i + 3 < checkedThrough) {
                int op1 = u(frame[i+1]), op2 = u(frame[i+2]);
                if (u(frame[i]) == 0x11 && op1 >= 0x10 && op1 <= 0x1F && op2 != 255)
                    hz = (op1 - 0x10) * 25.6 + op2 * 0.1;
                if (u(frame[i]) == 0x90 && op1 == 0x10 && op2 != 255)
                    amps = op2 * 14.0 / 51.0;
            }
            if (u(frame[i]) != 128) continue;
            if (u(frame[i + 1]) == 16) outside = u(frame[i + 2]);
            if (u(frame[i + 1]) == 32) inside = u(frame[i + 2]);
        }
        serviceDiagnostic = "CRC=" + (checkedThrough != 0 ? "ok" : "invalid") + " verified=" + verifiedStatus + " reduced=" + reducedStatus + " rxOffset=" + receive + " checkedEnd=" + checkedThrough + " segments=" + service;
        indoor = inside;
        outdoor = outside;
        outdoorQuiet = !verifiedStatus || reducedStatus || ambiguousQuiet ? null : quiet;
        quietTailOutsideCrc = outdoorQuiet != null && quietTail;
        energyQuarters = verifiedStatus && !energyConflict ? energy : null;
        compressorHz = Boolean.TRUE.equals(compressorRunning) && hz != null && hz == 0 ? null : hz;
        operatingAmps = Boolean.TRUE.equals(compressorRunning) && amps != null && amps == 0 ? null : amps;
    }

    static AirconFrame demo(AirconFrame old, java.util.Map<Field,Integer> settings) {
        boolean on = settings.getOrDefault(Field.POWER, old == null || old.on ? 1 : 0) == 1;
        int mode = settings.getOrDefault(Field.MODE, old == null ? HEAT : old.mode);
        int fan = settings.getOrDefault(Field.FAN, old == null ? 0 : old.fan);
        int temp = settings.getOrDefault(Field.TEMPERATURE, old == null ? 22 : (int)old.setpoint);
        int v = settings.getOrDefault(Field.VERTICAL, old == null ? 1 : old.vertical);
        int h = settings.getOrDefault(Field.HORIZONTAL, old == null ? 1 : old.horizontal);
        boolean e = settings.getOrDefault(Field.ENTRUST, old != null && Boolean.TRUE.equals(old.entrust) ? 1 : 0) == 1;
        boolean q = settings.getOrDefault(Field.SILENT, old != null && Boolean.TRUE.equals(old.outdoorQuiet) ? 1 : 0) == 1;
        if (settings.containsKey(Field.VERTICAL) || settings.containsKey(Field.HORIZONTAL)) e = false;
        byte[] b = new byte[46];
        b[21]=(byte)0x81; b[22]=4; b[23]=(byte)(mode | (on?1:0) | (v==0?64:0));
        b[24]=(byte)(FAN_CODES[fan] | Math.max(0,v-1)*16);
        b[25]=(byte)(temp*2); b[26]=(byte)143; b[30]=(byte)(on?2:0);
        b[32]=(byte)Math.max(0,h-1); b[33]=(byte)((h==0?1:0)|(e?4:0));
        b[39]=1; b[40]=(byte)0xDD; b[41]=(byte)0x80; b[42]=(byte)(q?32:0);
        int c=crc16(b,19); b[19]=(byte)c;b[20]=(byte)(c>>>8);
        c=crc16(b,21,44);b[44]=(byte)c;b[45]=(byte)(c>>>8);
        return new AirconFrame(b);
    }

    // Group 1 is the only owner-observed WF-RAC model group with Fan-only via Smart M-Air.
    // An actual verified on/complete Fan-only observation is required per local client.
    private boolean fanOnlyModelEvidence() {
        return !daikin && verifiedStatus && !reducedStatus && model == 1;
    }

    boolean fanOnlySeenAfter(boolean previouslySeen) {
        return fanOnlyModelEvidence() && (previouslySeen || (on && mode == FAN_ONLY));
    }

    boolean canWriteFanOnly(boolean observed) {
        return fanOnlyModelEvidence() && on && observed;
    }

    // A confirmed complete receive frame can prove a normal requested state is already true.
    // Exclude directions (which can cancel 3D Auto), ENTRUST and SILENT service commands.
    boolean alreadyMatchesOrdinary(java.util.Map<Field,Integer> settings) {
        if (!verifiedStatus || reducedStatus || daikin || settings.isEmpty()) return false;
        for (java.util.Map.Entry<Field,Integer> setting : settings.entrySet()) {
            Field field=setting.getKey();
            Integer value=setting.getValue();
            if (value==null) return false;
            switch(field) {
                case POWER: case MODE: case TEMPERATURE: case FAN: break;
                default: return false;
            }
            try { validate(field,value); } catch(IllegalArgumentException invalid) { return false; }
            switch(field) {
                case POWER: if (on!=(value==1)) return false; break;
                case MODE: if (mode!=value) return false; break;
                case TEMPERATURE: if (setpoint!=value) return false; break;
                case FAN: if (fan!=value || mode==DRY) return false; break;
                default: return false;
            }
        }
        return true;
    }

    boolean matchesEntrust(int value) {
        return verifiedStatus && !reducedStatus && (value == 0 || value == 1)
            && Boolean.valueOf(value == 1).equals(entrust);
    }

    boolean sameDisplay(AirconFrame other) {
        return other != null && daikin == other.daikin && on == other.on && mode == other.mode && Double.compare(setpoint,other.setpoint)==0
            && Double.compare(indoorC,other.indoorC)==0 && Double.compare(outdoorC,other.outdoorC)==0
            && fanSupported==other.fanSupported && temperatureSupported==other.temperatureSupported
            && fan == other.fan && vertical == other.vertical && horizontal == other.horizontal
            && indoor == other.indoor && outdoor == other.outdoor && verifiedStatus == other.verifiedStatus
            && java.util.Objects.equals(entrust, other.entrust)
            && java.util.Objects.equals(outdoorQuiet, other.outdoorQuiet)
            && java.util.Objects.equals(compressorRunning, other.compressorRunning)
            && java.util.Objects.equals(defrosting, other.defrosting)
            && java.util.Objects.equals(faultCode, other.faultCode);
    }

    static byte[] encode(Field field, int value) {
        validate(field, value);
        byte[] block = blankBlock();
        switch (field) {
            case POWER:
                block[2] = (byte) (2 | value);
                break;
            case MODE:
                block[2] = (byte) (32 | value);
                break;
            case TEMPERATURE:
                block[4] = (byte) (128 | value * 2);
                break;
            case FAN:
                block[3] = (byte) (8 | FAN_CODES[value]);
                break;
            case VERTICAL:
                block[12] = 8; // Cancel 3D Auto when explicitly setting a direction.
                block[2] = (byte) (value == 0 ? 0xC0 : 0x80);
                block[3] = (byte) (0x80 | Math.max(0, value - 1) * 16);
                break;
            case HORIZONTAL:
                block[12] = (byte) (8 | (value == 0 ? 3 : 2));
                block[11] = (byte) (16 | Math.max(0, value - 1));
                break;
            case ENTRUST:
                block[12] = (byte) (8 | (value == 1 ? 4 : 0));
                break;
        }
        return combine(block, blankBlock());
    }

    // Full control and receive blocks, using the current state from the module.
    byte[] encodeFull(Field field, int value) {
        return encodeFull(field, value, horizontal);
    }

    byte[] encodeFull(Field field, int value, int currentHorizontal) {
        return encodeFull(java.util.Collections.singletonMap(field, value), currentHorizontal);
    }

    byte[] encodeFull(java.util.Map<Field, Integer> settings, int currentHorizontal) {
        settings.forEach(AirconFrame::validate);
        int nextMode = settings.getOrDefault(Field.MODE, mode);
        int nextFan = settings.getOrDefault(Field.FAN, fan);
        int nextTemperature = settings.containsKey(Field.TEMPERATURE)
            ? settings.get(Field.TEMPERATURE) * 2 : (int) (setpoint * 2);
        boolean nextPower = settings.getOrDefault(Field.POWER, on ? 1 : 0) == 1;
        if (nextFan < 0 || nextTemperature == 0
                || (nextMode != 0 && nextMode != COOL && nextMode != HEAT && nextMode != DRY && nextMode != FAN_ONLY)) {
            throw new IllegalStateException("De module gaf geen bruikbare instellingen voor de opdracht.");
        }

        byte[] command = blankBlock();
        byte[] receive = blankBlock();
        command[2] = (byte) (0x22 | nextMode | (nextPower ? 1 : 0));
        command[3] = (byte) (8 | FAN_CODES[nextFan]);
        command[4] = (byte) (128 | nextTemperature);
        receive[0] = (byte) model;
        receive[2] = (byte) (nextMode | (nextPower ? 1 : 0));
        receive[3] = (byte) FAN_CODES[nextFan];
        receive[4] = (byte) nextTemperature;

        boolean entrustCommand = settings.containsKey(Field.ENTRUST);
        boolean automatic = entrustCommand ? settings.get(Field.ENTRUST) == 1
            : !settings.containsKey(Field.VERTICAL) && !settings.containsKey(Field.HORIZONTAL)
                && (state[12] & 0x0C) == 4 && nextMode == mode;
        int nextVertical = settings.getOrDefault(Field.VERTICAL, vertical);
        if (nextVertical >= 0 && !entrustCommand && !automatic) {
            command[2] |= (byte) (nextVertical == 0 ? 0xC0 : 0x80);
            if (nextVertical == 0) receive[2] |= 0x40;
            int angle = Math.max(0, nextVertical - 1) * 16;
            command[3] |= (byte) (0x80 | angle);
            receive[3] |= (byte) angle;
        }
        int nextHorizontal = settings.getOrDefault(Field.HORIZONTAL, currentHorizontal);
        if (nextHorizontal >= 0 && !entrustCommand && !automatic) {
            int angle = Math.max(0, nextHorizontal - 1);
            command[11] |= (byte) (16 | angle);
            command[12] |= (byte) (nextHorizontal == 0 ? 3 : 2);
            if (nextHorizontal == 0) receive[12] |= 1;
            else receive[11] |= (byte) angle;
        }
        command[12] |= automatic ? 12 : 8;
        if (automatic) receive[12] |= 4;
        command[8] |= state[8] & 8;
        receive[8] |= state[8] & 8;
        if (model == 1) {
            command[10] |= state[10] & 1;
            receive[10] |= state[10] & 1;
        }
        if (model == 1 || model == 2 || model == 3 || model == 4 || model == 6) {
            int selfClean = (state[15] & 1) != 0 ? 144 : 128;
            command[12] |= (byte) selfClean;
            receive[12] |= (byte) selfClean;
        }
        return combine(command, receive);
    }

    // WF-RAC operation data, documented in Mitsubishi-WF-RAC-Integration §5.4.
    // No setting bits: retain the current power value and cool/hot flag.
    byte[] encodeQuietSegment(boolean query, int value) {
        if (!verifiedStatus || reducedStatus || !on || (value != 0 && value != 1))
            throw new IllegalStateException("Unverified or inactive unit");
        byte[] command = blankBlock();
        command[2] = 1;
        command[8] = (byte) (state[8] & 8);
        command[19] = (byte) (query ? 0xDD : 0x21);
        command[20] = (byte) (query ? 0xFF : value);
        return combine(command, blankBlock());
    }

    private static void validate(Field field, int value) {
        boolean valid;
        switch (field) {
            case POWER: valid = value == 0 || value == 1; break;
            case MODE: valid = value == COOL || value == HEAT || value == DRY || value == FAN_ONLY; break;
            case TEMPERATURE: valid = value >= 18 && value <= 30; break;
            case FAN: valid = value >= 0 && value <= 4; break;
            case VERTICAL: valid = value >= 0 && value <= 4; break;
            case HORIZONTAL: valid = value >= 0 && value <= 7; break;
            case ENTRUST: valid = value == 0 || value == 1; break;
            default: valid = false;
        }
        if (!valid) throw new IllegalArgumentException("Ongeldige airco-instelling.");
    }

    private static byte[] blankBlock() {
        byte[] block = new byte[25];
        block[5] = (byte) 255;
        block[18] = 1;
        Arrays.fill(block, 19, 23, (byte) 255);
        return block;
    }

    private static byte[] combine(byte[] command, byte[] receive) {
        byte[] data = new byte[50];
        int offset = 0;
        for (byte[] block : new byte[][] {command, receive}) {
            int crc = crc16(block, 23);
            block[23] = (byte) crc;
            block[24] = (byte) (crc >>> 8);
            System.arraycopy(block, 0, data, offset, block.length);
            offset += block.length;
        }
        return data;
    }

    static int crc16(byte[] data, int length) {
        return crc16(data, 0, length);
    }

    private static int checkedReceiveEnd(byte[] frame, int receive) {
        if (crc16(frame, receive - 2) != littleEndian(frame, receive - 2)) return 0;
        int crcOffset = frame.length - 2;
        int received = littleEndian(frame, crcOffset);
        if (received == crc16(frame, receive, crcOffset)) return crcOffset;
        return receive == 25 && received == crc16(frame, 23, crcOffset - 2) ? crcOffset - 2 : 0;
    }

    private static int littleEndian(byte[] frame, int start) {
        return u(frame[start]) | (u(frame[start + 1]) << 8);
    }

    private static int crc16(byte[] data, int start, int end) {
        int crc = 65535;
        for (int i = start; i < end; i++) {
            crc ^= u(data[i]) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = ((crc << 1) ^ ((crc & 32768) != 0 ? 4129 : 0)) & 65535;
            }
        }
        return crc;
    }

    private static int u(byte value) { return value & 255; }
}
