package nl.iziairco;
import java.util.*;
public final class Rc3Smoke {
    static void check(boolean ok,String msg){if(!ok) throw new AssertionError(msg);}
    public static void main(String[] args){
        List<String> names=new ArrayList<>(), ids=new ArrayList<>();
        Map<String,AirconFrame> states=new HashMap<>();
        long next=1;
        ids.add("physical-unit");
        for(int i=1;i<=50;i++){
            long n=DemoNames.nextNumber("Demo Airco",next,names);
            check(n==i,"number "+i); next=n+1;
            names.add("Demo Airco "+n);
            String id=UUID.randomUUID().toString(); ids.add(id);
            states.put(id,AirconFrame.demo(null,Collections.emptyMap()));
        }
        check(new HashSet<>(names).size()==50 && new HashSet<>(ids).size()==51,"unique names and IDs");
        for(int i=1;i<=50;i++){
            Map<AirconFrame.Field,Integer> change=new EnumMap<>(AirconFrame.Field.class);
            change.put(AirconFrame.Field.POWER,i%2);
            change.put(AirconFrame.Field.TEMPERATURE,18+i%12);
            states.put(ids.get(i),AirconFrame.demo(states.get(ids.get(i)),change));
        }
        for(int i=1;i<=50;i++){
            AirconFrame frame=states.get(ids.get(i));
            check(frame.on==(i%2==1) && frame.setpoint==18+i%12,"independent demo "+i);
        }
        List<String> moved=OverviewOrder.move(ids,ids.get(50),1);
        check(OverviewOrder.isPermutation(ids,moved)&&moved.get(0).equals("physical-unit"),"mixed order");
        check(Arrays.asList(String.join(",",moved).split(",")).equals(moved),"serialized order");
        names.remove(1); names.set(0,"Demo Airco 51");
        check(DemoNames.nextNumber("Demo Airco",next,names)==52,"deleted/readded renamed conflict");
        for(int hour=0;hour<24;hour++){
            String expected=hour<6?"night":hour<12?"morning":hour<18?"afternoon":"evening";
            check(StartupGreeting.key(hour).equals("welcome."+expected),"hour "+hour);
        }
        long now=1700000000000L, due=UpdateSchedule.next(now);
        check(due-now==21600000L,"six hours");
        check(UpdateSchedule.delay(now,due,0,false)==UpdateSchedule.INTERVAL,"actual six-hour deadline");
        check(UpdateSchedule.delay(now,due,due+600000L,false)==UpdateSchedule.INTERVAL+600000L,"later server retry deadline");
        check(UpdateSchedule.delay(now-3600000L,due,0,false)==UpdateSchedule.INTERVAL+3600000L,"clock moved backward");
        check(UpdateSchedule.delay(due+1,due,0,false)==0,"clock moved forward past deadline");
        check(UpdateSchedule.delay(due-1000,due,0,false)==1000,"deadline");
        check(UpdateSchedule.delay(due,due,0,false)==0,"persisted deadline due");
        check(UpdateSchedule.delay(due,due,due+5000,false)==5000,"retry cooldown");
        check(UpdateSchedule.delay(due,due,0,true)==60000,"busy");
        System.out.println("RC3 model tests passed: 50 independent demo frames, IDs/names/order, 24 greeting hours, six-hour schedule");
    }
}
