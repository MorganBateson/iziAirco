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
        System.out.println("Detail order smoke tests passed");
    }
}
