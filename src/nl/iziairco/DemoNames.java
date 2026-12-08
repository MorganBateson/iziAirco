package nl.iziairco;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
final class DemoNames {
    private DemoNames() {}
    static long nextNumber(String base,long next,Collection<String> existing) {
        Set<String> used=new HashSet<>();
        for(String name:existing) if(name!=null) used.add(name.toLowerCase(Locale.ROOT));
        long candidate=Math.max(1L,next);
        if(candidate==Long.MAX_VALUE) candidate=1L;
        while(used.contains((base+" "+candidate).toLowerCase(Locale.ROOT))) {
            candidate=candidate==Long.MAX_VALUE-1?1L:candidate+1;
        }
        return candidate;
    }
}
