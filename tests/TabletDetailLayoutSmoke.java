package nl.iziairco;
import java.util.ArrayList;
import java.util.List;

public final class TabletDetailLayoutSmoke {
    static void check(boolean ok,String msg) { if(!ok) throw new AssertionError(msg); }
    public static void main(String[] args) {
        DetailPanelOrder phone=new DetailPanelOrder(null);
        List<String> visible=phone.visible();
        TabletDetailLayout tablet=new TabletDetailLayout(null,phone);
        String initial=tablet.save();
        check(initial.equals("readings;modes;temperature,fan;flow;entrust,high_power;economy,silent;sensor;log"),"default");
        check(tablet.move("temperature",new TabletDetailLayout.Target(1,1,true),visible),"right half insertion");
        check(tablet.save().startsWith("readings;,temperature;modes;,fan;"),"preserve right and original half");
        check(!tablet.accepts("flow",new TabletDetailLayout.Target(1,0,false),visible),"wide cannot occupy half");
        check(!tablet.accepts("economy",new TabletDetailLayout.Target(1,0,false),visible),"compact cannot occupy tall");
        check(tablet.move("fan",new TabletDetailLayout.Target(1,0,false),visible),"fill compatible left");
        check(tablet.save().startsWith("readings;fan,temperature;modes;"),"paired tall cells");
        check(tablet.move("fan",new TabletDetailLayout.Target(1,1,false),visible),"swap compatible");
        check(tablet.save().startsWith("readings;temperature,fan;"),"swap");
        check(phone.hide("temperature"),"hide");
        List<TabletDetailLayout.Row> rows=tablet.visibleRows(phone.visible());
        check(rows.get(1).left==null && "fan".equals(rows.get(1).right),"reserved hidden slot");
        check(!tablet.accepts("fan",new TabletDetailLayout.Target(1,0,false),phone.visible()),"hidden slot reserved");
        check(phone.restore("temperature"),"restore");
        check(tablet.visibleRows(phone.visible()).get(1).left.equals("temperature"),"original tablet cell restored");
        TabletDetailLayout restored=new TabletDetailLayout(tablet.save(),phone);
        check(restored.save().equals(tablet.save()),"round trip");
        check(new TabletDetailLayout("temperature,flow",new DetailPanelOrder(null)).save().equals(initial),"invalid fallback");
        check(tablet.visibleOrder(phone.visible()).size()==11,"all panels");
        for(String id:new ArrayList<>(visible)) {
            TabletDetailLayout copy=new TabletDetailLayout(tablet.save(),phone);
            int col=TabletDetailLayout.kind(id)==TabletDetailLayout.Kind.FULL?0:1;
            copy.move(id,new TabletDetailLayout.Target(copy.rowCount(),col,true),visible);
            check(copy.visibleOrder(visible).size()==11,"no loss");
            check(new TabletDetailLayout(copy.save(),phone).save().equals(copy.save()),"valid persisted model");
        }
        System.out.println("Tablet detail grid smoke passed");
    }
}
