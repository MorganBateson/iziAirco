package nl.iziairco;

import java.util.*;
public final class DetailOrderSmoke {
    static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }
    public static void main(String[] args) {
        DetailPanelOrder first = new DetailPanelOrder(null);
        DetailPanelOrder second = new DetailPanelOrder(null);
        check(first.visible().equals(DetailPanelOrder.DEFAULT), "default order");
        check(first.hide("temperature"), "hide temperature");
        check(first.hidden().equals(Collections.singletonList("temperature")), "hidden identity");
        check(first.visible().get(2).equals("fan"), "rank compact");
        check(first.restore("temperature"), "restore");
        check(first.visible().get(2).equals("fan") && first.visible().get(3).equals("temperature"), "rank collision");
        check(second.visible().equals(DetailPanelOrder.DEFAULT), "independent units");
        check(first.move("sensor",0), "move sensor");
        check(!first.move("sensor",0), "same slot");
        check(first.hide("sensor") && first.hide("silent"), "multiple hidden");
        String stored = first.save();
        DetailPanelOrder reloaded = new DetailPanelOrder(stored);
        check(stored.equals(reloaded.save()), "restart persistence");
        check(reloaded.restore("silent") && reloaded.restore("sensor"), "restore multiple");
        check(reloaded.hidden().isEmpty(), "none hidden");
        for (String id : DetailPanelOrder.DEFAULT) check(reloaded.hide(id),"hide all "+id);
        check(reloaded.visible().isEmpty(),"empty visible");
        check(new DetailPanelOrder(reloaded.save()).visible().isEmpty(),"persist all hidden");
        check(reloaded.restore("log") && reloaded.visible().size()==1,"restore when empty");
        check(new DetailPanelOrder("modes,modes,unknown;fan:999").visible().size()==DetailPanelOrder.DEFAULT.size(),"malformed state recovery");
        // IZ-022: old visible/hidden HIGH POWER must not reappear, and a
        // previously hidden last panel (rank 10) must stay hidden.
        DetailPanelOrder legacyVisible=new DetailPanelOrder("sensor,high_power,modes,readings,temperature,fan,flow,entrust,economy,silent;log:10");
        check(legacyVisible.visible().equals(Arrays.asList("sensor","modes","readings","temperature","fan","flow","entrust","economy","silent")),"preserve custom visible order");
        check(legacyVisible.hidden().equals(Collections.singletonList("log")),"preserve legacy last hidden rank");
        check(!legacyVisible.hide("high_power") && !legacyVisible.restore("high_power"),"retired panel unavailable");
        check(!legacyVisible.save().contains("high_power"),"retired ID not persisted");
        check(new DetailPanelOrder(legacyVisible.save()).hidden().equals(legacyVisible.hidden()),"hidden roundtrip");
        DetailPanelOrder legacyHidden=new DetailPanelOrder("readings,modes,temperature,fan,flow,entrust,economy,silent,sensor;high_power:6,log:10");
        check(legacyHidden.hidden().equals(Collections.singletonList("log")),"retired previously hidden ID excluded");
        check(legacyHidden.restore("log") && legacyHidden.visible().contains("economy") && legacyHidden.visible().size()==10,"restore remaining panels");
        DetailPanelOrder oldAllHidden=new DetailPanelOrder(";readings:0,modes:1,temperature:2,fan:3,flow:4,entrust:5,high_power:6,economy:7,silent:8,sensor:9,log:10");
        check(oldAllHidden.visible().isEmpty() && oldAllHidden.hidden().size()==10,"all surviving hidden panels stay hidden");
        check(!new DetailPanelOrder("readings;log:999").hidden().contains("log"),"invalid rank still rejected");
        System.out.println("IZ-022 phone panel migration PASS: retired visible/hidden ID, preserved order, last hidden rank and all-hidden state");
        System.out.println("Detail order smoke tests passed");
    }
}
