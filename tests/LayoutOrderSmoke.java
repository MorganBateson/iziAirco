package nl.iziairco;

import java.util.Arrays;
import java.util.List;

public final class LayoutOrderSmoke {
    private static void check(boolean condition,String message) {
        if(!condition) throw new AssertionError(message);
    }
    private static void order(List<String> original,String id,int slot,String... expected) {
        check(OverviewOrder.move(original,id,slot).equals(Arrays.asList(expected)),"move "+id+" slot "+slot);
    }
    public static void main(String[] args) {
        List<String> a=Arrays.asList("a","b","c");
        order(a,"c",0,"c","a","b");
        order(a,"a",3,"b","c","a");
        order(a,"c",1,"a","c","b");
        order(a,"a",2,"b","a","c");
        order(a,"b",1,"a","b","c");
        order(a,"b",2,"a","b","c");
        order(a,"z",0,"a","b","c");
        order(a,"a",-1,"a","b","c");
        order(a,"a",4,"a","b","c");
        check(a.equals(Arrays.asList("a","b","c")),"original unchanged");
        check(OverviewOrder.isPermutation(a,Arrays.asList("c","a","b")),"valid order");
        check(!OverviewOrder.isPermutation(a,Arrays.asList("a","a","c")),"duplicate rejected");
        check(!OverviewOrder.isPermutation(a,Arrays.asList("a","b","d")),"different IDs rejected");
        check(!OverviewOrder.isPermutation(a,Arrays.asList("a","b")),"missing ID rejected");
        check(!AdaptiveLayout.masterDetail(599,1f),"phone");
        check(!AdaptiveLayout.masterDetail(839,1f),"medium fallback");
        check(AdaptiveLayout.masterDetail(840,1f),"expanded");
        check(!AdaptiveLayout.masterDetail(840,1.3f),"large font fallback");
        check(AdaptiveLayout.railWidth(900)==300,"one-third rail");
        check(AdaptiveLayout.detailColumns(900,1f),"two detail controls");
        check(!AdaptiveLayout.detailColumns(900,1.3f),"large font stacked");
        check(AdaptiveLayout.featureColumns(1600,1f)==4,"four feature columns");
        System.out.println("Layout and overview order smoke tests passed");
    }
}
