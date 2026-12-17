package nl.iziairco;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

final class ExternalPrioritySmoke {
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
    private static AirconFrame change(AirconFrame frame, AirconFrame.Field field, int value) {
        return AirconFrame.demo(frame, Collections.singletonMap(field, value));
    }
    private static Map<AirconFrame.Field,Integer> none() { return Collections.emptyMap(); }
    public static void main(String[] args) throws Exception {
        AirconFrame base=AirconFrame.demo(null,none());
        AirconFrame warmer=change(base,AirconFrame.Field.TEMPERATURE,25);
        AirconFrame off=change(warmer,AirconFrame.Field.POWER,0);
        check(ExternalPriority.unexplained(base,warmer,none()).contains(AirconFrame.Field.TEMPERATURE),"external setpoint");
        check(ExternalPriority.unexplained(warmer,off,none()).contains(AirconFrame.Field.POWER),"external OFF");
        check(ExternalPriority.unexplained(off,warmer,none()).contains(AirconFrame.Field.POWER),"external ON");
        check(ExternalPriority.unexplained(base,base,none()).isEmpty(),"unchanged");
        check(ExternalPriority.unexplained(null,base,none()).isEmpty(),"no baseline");
        byte[] broken=new byte[46];broken[39]=1;
        check(ExternalPriority.unexplained(base,new AirconFrame(broken),none()).isEmpty(),"invalid CRC ignored");
        check(ExternalPriority.unexplained(base,change(base,AirconFrame.Field.HORIZONTAL,4),none())
            .contains(AirconFrame.Field.HORIZONTAL),"known fixed vane");
        check(ExternalPriority.unexplained(base,change(base,AirconFrame.Field.HORIZONTAL,0),none()).isEmpty(),"unproven horizontal swing ignored");
        Map<AirconFrame.Field,Integer> ownTemp=Collections.singletonMap(AirconFrame.Field.TEMPERATURE,25);
        check(ExternalPriority.unexplained(base,warmer,ownTemp).isEmpty(),"own confirmed setting not external");
        check(ExternalPriority.unexplained(base,off,ownTemp).contains(AirconFrame.Field.POWER),
            "matching own temperature does not hide unrelated external OFF");

        CommandBuffer first=new CommandBuffer(), second=new CommandBuffer();
        first.request(AirconFrame.Field.TEMPERATURE,25,22,0);
        second.request(AirconFrame.Field.TEMPERATURE,26,22,0);
        // Detected during a normal status read while an unsent local intent is queued.
        if(!ExternalPriority.unexplained(base,warmer,none()).isEmpty()) first.clear();
        check(!first.hasQueued() && second.hasQueued(),"external change only clears affected unit");
        first.request(AirconFrame.Field.TEMPERATURE,25,22,0);
        CommandBuffer.Batch batch=first.begin(2000,true,f->22);
        check(batch!=null,"dispatched batch");
        first.request(AirconFrame.Field.FAN,2,base.fan,2100);
        ExternalPriority.Context context=new ExternalPriority.Context(base,none());
        int writes=0;
        try {
            context.check(warmer); // The external setpoint equals the UNSENT local target.
            writes++;
        } catch (ExternalPriority.Preempted stopped) {
            check(stopped.observation==warmer && stopped.fields.contains(AirconFrame.Field.TEMPERATURE),"verified observation carried");
            first.clear();
        }
        check(writes==0 && !batch.retryCurrent() && !first.isPending() && second.hasQueued(),
            "preflight stops write and clears newer unsent work only on this unit");
        context.check(base);
        new ExternalPriority.Context(base,ownTemp).check(warmer); // previously attempted target can explain change

        // Once sent, the command's actual response is checked rather than treating it
        // as a canceled attempt. Unrelated change can still discard waiting intents.
        first.request(AirconFrame.Field.TEMPERATURE,25,22,0);
        CommandBuffer.Batch sent=first.begin(2000,true,f->22);
        first.request(AirconFrame.Field.FAN,2,base.fan,2100);
        ConnectionFeedback.Command feedback=new ConnectionFeedback.Command();
        feedback.writeAttempted();
        check(!ExternalPriority.unexplained(base,off,sent.settings).isEmpty(),"post-write external result");
        first.complete(sent); first.clear();
        check(feedback.outcome(true)==ConnectionFeedback.Outcome.UNCONFIRMED && !first.hasQueued(),
            "attempted command remains unconfirmed, no replay");
        EnumMap<AirconFrame.Field,Integer> modeIntent=new EnumMap<>(AirconFrame.Field.class);
        modeIntent.put(AirconFrame.Field.MODE,AirconFrame.COOL);
        AirconFrame preset=change(change(base,AirconFrame.Field.MODE,AirconFrame.COOL),AirconFrame.Field.FAN,2);
        check(ExternalPriority.unexplained(base,preset,modeIntent).isEmpty(),"confirmed mode preset is not external");
        AirconFrame dk=new AirconFrame(true,AirconFrame.HEAT,22,1,18,6,null,true,true);
        AirconFrame dkOff=new AirconFrame(false,AirconFrame.HEAT,22,1,18,6,null,true,true);
        check(ExternalPriority.unexplained(dk,dkOff,none()).contains(AirconFrame.Field.POWER),"Daikin verified control");
        AirconFrame dkUnknown=new AirconFrame(true,AirconFrame.HEAT,Double.NaN,-1,18,6,null,false,false);
        check(ExternalPriority.unexplained(dk,dkUnknown,none()).isEmpty(),"unsupported Daikin fields not inferred");
        System.out.println("ExternalPrioritySmoke PASS: verified deltas, own attribution, per-unit queue and dispatch preemption, attempted write, preset and unknown-state safety");
    }
}
