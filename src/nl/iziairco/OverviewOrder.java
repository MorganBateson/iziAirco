package nl.iziairco;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;

/** Stable-ID order only; a slot is an insertion boundary in the original list. */
final class OverviewOrder {
    private OverviewOrder() {}

    static boolean isPermutation(Collection<String> expected,List<String> proposed) {
        return expected.size()==proposed.size()
            && new HashSet<>(proposed).size()==proposed.size()
            && new HashSet<>(expected).equals(new HashSet<>(proposed));
    }

    static List<String> move(List<String> original,String id,int slot) {
        List<String> result=new ArrayList<>(original);
        int source=result.indexOf(id);
        if(source<0 || slot<0 || slot>result.size()) return result;
        result.remove(source);
        int index=slot>source?slot-1:slot;
        result.add(index,id);
        return result;
    }
}
