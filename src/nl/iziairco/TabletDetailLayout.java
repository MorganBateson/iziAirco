package nl.iziairco;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Two-column tablet layout. Every panel has a fixed native type; hidden panels keep their cells. */
final class TabletDetailLayout {
    enum Kind { FULL, TALL, COMPACT }
    static Kind kind(String id) {
        if ("temperature".equals(id) || "fan".equals(id)) return Kind.TALL;
        if ("entrust".equals(id) || "economy".equals(id) || "silent".equals(id))
            return Kind.COMPACT;
        return Kind.FULL;
    }
    static final class Row {
        final int index;
        final Kind kind;
        final String left,right;
        Row(int index,Kind kind,String left,String right) {
            this.index=index;this.kind=kind;this.left=left;this.right=right;
        }
    }
    static final class Target {
        final int row,column;
        final boolean insert;
        Target(int row,int column,boolean insert) {
            this.row=row;this.column=column;this.insert=insert;
        }
    }
    private final List<String[]> rows = new ArrayList<>();
    TabletDetailLayout(String saved,DetailPanelOrder phone) {
        if (!parse(saved)) {
            rows.clear();
            DetailPanelOrder full=new DetailPanelOrder(phone.save());
            for(String id:full.hidden()) full.restore(id);
            for(String id:full.visible()) {
                Kind type=kind(id);
                String[] last=rows.isEmpty()?null:rows.get(rows.size()-1);
                if(type!=Kind.FULL && last!=null && last.length==2 && last[1]==null && kind(last[0])==type)
                    last[1]=id;
                else rows.add(type==Kind.FULL?new String[]{id}:new String[]{id,null});
            }
        }
    }
    private boolean parse(String saved) {
        if(saved==null || saved.isEmpty()) return false;
        Set<String> seen=new HashSet<>();
        boolean retiredHighPowerSeen=false;
        for(String line:saved.split(";",-1)) {
            String[] cells=line.split(",",-1);
            if(cells.length<1 || cells.length>2) return false;
            Kind type=null;
            for(int i=0;i<cells.length;i++) {
                String id=cells[i];
                if(id.isEmpty()) { cells[i]=null;continue; }
                // Migrate old compact cells without rebuilding the user's grid.
                if("high_power".equals(id)) {
                    if(retiredHighPowerSeen || cells.length!=2 || (type!=null && type!=Kind.COMPACT)) return false;
                    retiredHighPowerSeen=true;
                    type=Kind.COMPACT;
                    cells[i]=null;
                    continue;
                }
                if(!DetailPanelOrder.DEFAULT.contains(id) || !seen.add(id)) return false;
                if(type!=null && type!=kind(id)) return false;
                type=kind(id);
            }
            if(type==null || (type==Kind.FULL)!=(cells.length==1)) return false;
            if(cells[0]!=null || (cells.length==2 && cells[1]!=null)) rows.add(cells);
        }
        return seen.size()==DetailPanelOrder.DEFAULT.size();
    }
    List<Row> visibleRows(List<String> visible) {
        List<Row> out=new ArrayList<>();
        for(int i=0;i<rows.size();i++) {
            String[] cells=rows.get(i);
            String left=cells[0],right=cells.length==2?cells[1]:null;
            Kind type=kind(left!=null?left:right);
            if(!visible.contains(left)) left=null;
            if(!visible.contains(right)) right=null;
            if(left!=null || right!=null) out.add(new Row(i,type,left,right));
        }
        return out;
    }
    List<String> visibleOrder(List<String> visible) {
        List<String> out=new ArrayList<>();
        for(Row row:visibleRows(visible)) {
            if(row.left!=null) out.add(row.left);
            if(row.right!=null) out.add(row.right);
        }
        return out;
    }
    int rowCount() { return rows.size(); }
    private int[] locate(String id) {
        for(int r=0;r<rows.size();r++) for(int c=0;c<rows.get(r).length;c++)
            if(id.equals(rows.get(r)[c])) return new int[]{r,c};
        return null;
    }
    boolean accepts(String id,Target target,List<String> visible) {
        if(id==null || !visible.contains(id) || locate(id)==null || target==null) return false;
        Kind type=kind(id);
        if(target.column<0 || target.column>(type==Kind.FULL?0:1)) return false;
        if(target.insert) return target.row>=0 && target.row<=rows.size();
        if(type==Kind.FULL || target.row<0 || target.row>=rows.size()) return false;
        String[] destination=rows.get(target.row);
        if(destination.length!=2 || kind(destination[0]!=null?destination[0]:destination[1])!=type) return false;
        String occupant=destination[target.column];
        return occupant==null || visible.contains(occupant);
    }
    boolean move(String id,Target target,List<String> visible) {
        if(!accepts(id,target,visible)) return false;
        String before=save();
        int[] source=locate(id);
        String[] from=rows.get(source[0]);
        if(target.insert) {
            from[source[1]]=null;
            String[] inserted=kind(id)==Kind.FULL?new String[]{id}:new String[2];
            inserted[target.column]=id;
            rows.add(target.row,inserted);
        } else {
            String[] to=rows.get(target.row);
            String occupant=to[target.column];
            from[source[1]]=occupant;
            to[target.column]=id;
        }
        rows.removeIf(row->row[0]==null && (row.length==1 || row[1]==null));
        return !before.equals(save());
    }
    Target accessibleTarget(String id,int direction,List<String> visible) {
        List<String> order=visibleOrder(visible);
        int index=order.indexOf(id),next=index+direction;
        if(index<0 || next<0 || next>=order.size() || Math.abs(direction)!=1) return null;
        String other=order.get(next);
        int[] source=locate(id), dest=locate(other);
        if(kind(id)!=Kind.FULL && kind(id)==kind(other)) return new Target(dest[0],dest[1],false);
        return new Target(dest[0]+(direction>0?1:0),source[1],true);
    }
    String save() {
        List<String> encoded=new ArrayList<>();
        for(String[] cells:rows) {
            String left=cells[0]==null?"":cells[0];
            encoded.add(cells.length==1?left:left+","+(cells[1]==null?"":cells[1]));
        }
        return String.join(";",encoded);
    }
}
