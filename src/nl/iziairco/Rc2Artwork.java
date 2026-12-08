package nl.iziairco;

import android.content.Context;
import android.graphics.*;
import android.view.View;

final class Rc2Artwork extends View {
    private final String kind;
    private final int color;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    Rc2Artwork(Context context, String kind, int color) {
        super(context);
        this.kind = kind;
        this.color = color;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private void lines(Canvas c, float... points) {
        Path path = new Path();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        c.drawPath(path, p);
    }

    @Override protected void onDraw(Canvas c) {
        if ("waves".equals(kind)) { waves(c); return; }
        if ("unit".equals(kind) || "air".equals(kind)) { unit(c); return; }
        float scale = Math.min(getWidth(), getHeight()) / 24f;
        c.save();
        c.translate((getWidth() - 24 * scale) / 2, (getHeight() - 24 * scale) / 2);
        c.scale(scale, scale);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.7f);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        switch (kind) {
            case "back": lines(c, 12,5,5,12,12,19); lines(c,5,12,20,12); break;
            case "chevron": lines(c,9,5,16,12,9,19); break;
            case "down": lines(c,6,9,12,15,18,9); break;
            case "up": lines(c,6,15,12,9,18,15); break;
            case "stats":
                for (int i=0;i<4;i++) c.drawLine(4+i*5,20,4+i*5,15-(i%3)*5,p);
                break;
            case "power": c.drawArc(4,4,20,20,-45,270,false,p); lines(c,12,2,12,12); break;
            case "cool":
                for(int i=0;i<6;i++) {
                    lines(c,12,12,12,2); lines(c,9,4,12,7,15,4); c.rotate(60,12,12);
                }
                break;
            case "heat":
                c.drawCircle(12,12,4.2f,p);
                for(int i=0;i<8;i++){ lines(c,12,2,12,4.5f); c.rotate(45,12,12); }
                break;
            case "drop":
                Path d=new Path(); d.moveTo(12,2);d.cubicTo(9,7,5,10,5,15);d.cubicTo(5,24,19,24,19,15);
                d.cubicTo(19,10,15,7,12,2);c.drawPath(d,p);break;
            case "fan":
                for(int i=0;i<4;i++) {
                    c.drawOval(10,2,17,10,p); c.rotate(90,12,12);
                }
                c.drawCircle(12,12,1.3f,p);break;
            case "globe":
                c.drawCircle(12,12,10,p);c.drawOval(7,2,17,22,p); lines(c,3,8,21,8); lines(c,3,16,21,16); break;
            case "update":
                c.drawArc(3,3,21,21,194,146,false,p);c.drawArc(3,3,21,21,14,146,false,p);
                lines(c,21,4,21,9,16,9);lines(c,3,20,3,15,8,15);break;
            case "send":
                lines(c,2,10,22,3,17,21,11,14,2,10);lines(c,11,14,22,3);break;
            case "plus": lines(c,12,4,12,20);lines(c,4,12,20,12);break;
            case "trash":
                lines(c,4,6,20,6);lines(c,9,6,9,3,15,3,15,6);
                lines(c,6,6,7,21,17,21,18,6);lines(c,10,10,10,17);lines(c,14,10,14,17);break;
            case "file":
                lines(c,5,2,14,2,19,7,19,22,5,22,5,2);lines(c,14,2,14,7,19,7);
                lines(c,8,11,16,11);lines(c,8,15,16,15);lines(c,8,19,13,19);break;
            case "tapo":
                c.drawRoundRect(9,2,15,17,3,3,p);c.drawCircle(12,17,5,p);lines(c,12,7,12,17);break;
            case "community":
                c.drawCircle(8,7,3.8f,p);c.drawCircle(17,9,3,p);
                c.drawRoundRect(2,13,14,21,3,3,p);lines(c,16,15,20,15,22,18,22,21,17,21);break;
            case "shield":
                lines(c,12,2,21,6,20,15,17,19,12,22,7,19,4,15,3,6,12,2);lines(c,8,12,11,15,16,9);break;
            case "info":
                c.drawCircle(12,12,10,p);lines(c,12,11,12,17);c.drawCircle(12,7,.6f,p);break;
            case "home":
                lines(c,2,11,12,2,22,11);lines(c,5,9,5,21,10,21,10,15,14,15,14,21,19,21,19,9);break;
            case "cloud":
                Path cloud=new Path();cloud.moveTo(5,17);cloud.cubicTo(-1,15,2,8,6,8);cloud.cubicTo(8,0,19,3,19,9);
                cloud.cubicTo(25,10,23,17,19,17);cloud.close();c.drawPath(cloud,p);lines(c,12,18,12,23);break;
            case "flow":
                lines(c,2,7,17,7,14,4);lines(c,17,7,14,10);lines(c,5,13,22,13,19,10);lines(c,22,13,19,16);lines(c,2,19,14,19);break;
            case "cube":
                lines(c,12,2,21,7,21,17,12,22,3,17,3,7,12,2);lines(c,3,7,12,12,21,7);lines(c,12,12,12,22);break;
            case "moon":
                Path moon=new Path();moon.moveTo(13,2);moon.cubicTo(1,1,-1,20,12,22);moon.cubicTo(18,23,22,18,22,14);
                moon.cubicTo(13,19,7,11,13,2);c.drawPath(moon,p);break;
            case "bolt": lines(c,13,2,5,13,11,13,9,22,19,10,13,10,13,2);break;
            case "leaf":
                Path leaf=new Path();leaf.moveTo(4,20);leaf.cubicTo(4,9,7,4,21,3);leaf.cubicTo(22,16,14,20,7,17);
                c.drawPath(leaf,p);lines(c,4,20,16,9);break;
            case "external":
                lines(c,11,5,4,5,4,20,19,20,19,13);lines(c,13,3,21,3,21,11);lines(c,21,3,10,14);break;
            default: break;
        }
        p.setStyle(Paint.Style.FILL);
        c.restore();
    }

    private void waves(Canvas c) {
        float w=getWidth(), h=getHeight();
        float top = 16 * getResources().getDisplayMetrics().density;
        float depth = Math.max(0, h - top);
        for (int i=0;i<2;i++) {
            float y=top+depth*(.29f+i*.21f);
            Path wave=new Path();
            wave.moveTo(0,y);
            wave.cubicTo(w*.26f,y-depth*.36f,w*.38f,y+depth*.51f,w*.59f,y+depth*.22f);
            wave.cubicTo(w*.76f,y-depth*.02f,w*.88f,y-depth*.39f,w,y-depth*.22f);
            wave.lineTo(w,h);wave.lineTo(0,h);wave.close();
            p.setShader(new LinearGradient(0,y,0,h,i==0?0xFFB4DBFA:0xFF69B5F5,
                i==0?0xFFD8EEFE:0xFFD3EBFF,Shader.TileMode.CLAMP));
            c.drawPath(wave,p);
        }
        p.setShader(null);
    }

    private void unit(Canvas c) {
        float scale=Math.min(getWidth()/144f,getHeight()/("air".equals(kind)?84f:54f));
        c.save();c.translate((getWidth()-144*scale)/2, (getHeight()-("air".equals(kind)?84:54)*scale)/2);
        c.scale(scale,scale);
        if ("air".equals(kind)) {
            p.setShader(new LinearGradient(0,39,0,81,0xCC328FE1,0x000D8EEA,Shader.TileMode.CLAMP));
            for(int i=0;i<7;i++){
                float x=26+i*15, spread=(i-3)*7;
                Path beam=new Path();beam.moveTo(x,39);beam.lineTo(x+7,39);
                beam.lineTo(x+spread+14,81);beam.lineTo(x+spread-7,81);beam.close();c.drawPath(beam,p);
            }
            p.setShader(null);
        }
        for(int i=5;i>=0;i--){
            p.setColor(0x10245788);
            c.drawRoundRect(6-i*.65f,11+i*.5f,138+i*.65f,46+i*.8f,9,9,p);
        }
        p.setShader(new LinearGradient(0,4,0,43,new int[]{0xFFFFFFFF,0xFFE6F0FC,0xFFBCD2E9},null,Shader.TileMode.CLAMP));
        c.drawRoundRect(6,5,138,45,8,8,p);p.setShader(null);
        p.setColor(0xFFB0C7E0);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);
        c.drawRoundRect(6,5,138,45,8,8,p);p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);c.drawRoundRect(10,7,134,10,2,2,p);
        p.setColor(0xFF142841);c.drawRoundRect(13,36,131,42,3,3,p);
        p.setColor(0xFF58748F);c.drawRoundRect(15,40,129,42,1,1,p);
        p.setColor(0xFF91A9C0);c.drawRoundRect(110,15,124,17,1,1,p);
        c.restore();
    }
}
