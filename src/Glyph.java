// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Console navigation art, drawn on a 24-unit grid. */
final class Glyph extends Drawable {
    private final Path path = new Path();
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int size;
    Glyph(int kind, int color, int pixels) {
        size = pixels;
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.9f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setColor(color);
        switch(kind) {
            case 0:
                lines(3,10,12,2,21,10,21,21,15,21,15,14,9,14,9,21,3,21,3,10); break;
            case 1:
                lines(3,8,20,8,15,3); lines(21,16,4,16,9,21); break;
            case 2:
                lines(3,3,8,3,10,8,7,11);
                path.quadTo(9,15,13,17); path.lineTo(16,14); path.lineTo(21,16);
                path.lineTo(21,21); path.cubicTo(12,23,1,12,3,3); break;
            case 3:
                box(6,2,18,22,3); lines(11,18,13,18); break;
            case 4:
                lines(2,6,2,20,22,20,22,7,12,7,10,4,2,4,2,6); lines(2,10,22,10); break;
            case 5:
                for(int x:new int[]{3,14}) for(int y:new int[]{3,14}) box(x,y,x+7,y+7,2); break;
            case 6:
                lines(2,7,7,7,9,4,15,4,17,7,22,7,22,20,2,20,2,7); circle(12,13,4); break;
            case 7:
                circle(12,12,9.5f); lines(12,11,12,17); lines(12,7,12,7.2f); break;
            case 8:
                for(int r:new int[]{5,10,15}) path.addArc(12-r,20-r,12+r,20+r,229,82);
                circle(12,20,.6f); break;
            case 9:
                lines(5,6,18,17,11,22,11,2,18,7,5,18); break;
            case 10:
                lines(2,9,6,9,12,4,12,20,6,15,2,15,2,9);
                path.addArc(6,7,17,17,-45,90); path.addArc(2,3,21,21,-45,90); break;
            case 11:
                path.moveTo(7,19); path.lineTo(3,22); path.lineTo(3,16);
                path.cubicTo(-1,9,5,3,12,3); path.cubicTo(25,3,25,20,12,20);
                path.quadTo(9,20,7,19); lines(8,10,16,10); lines(8,14,13,14); break;
            case 12:
                for(int i=0;i<32;i++) {
                    double a=(i+.5)*Math.PI/16;
                    float r=(i%4==1||i%4==2)?10:8;
                    float x=12+r*(float)Math.cos(a),y=12+r*(float)Math.sin(a);
                    if(i==0) path.moveTo(x,y); else path.lineTo(x,y);
                }
                path.close(); circle(12,12,3.5f); break;
            case 13:
                circle(12,7,4); path.moveTo(4,21); path.cubicTo(4,11,20,11,20,21); break;
            case 14: lines(5,12,19,12); lines(12,5,12,19); break;
            case 15: circle(10,10,7); lines(15,15,21,21); break;
            case 16: box(5,4,19,22,3);box(9,2,15,6,1);lines(9,11,15,11);lines(9,15,13,15);break;
            case 17: lines(8,6,12,2,16,6);lines(12,2,12,15);lines(8,10,4,10,4,21,20,21,20,10,16,10);break;
            case 18: lines(15,4,7,12,15,20);break;
            case 19: lines(5,12,19,12);lines(13,6,19,12,13,18);break;
            default: throw new IllegalArgumentException("Unknown glyph");
        }
    }
    private void lines(float... points) {
        path.moveTo(points[0],points[1]);
        for(int i=2;i<points.length;i+=2) path.lineTo(points[i],points[i+1]);
    }
    private void circle(float x,float y,float r){ path.addCircle(x,y,r,Path.Direction.CW); }
    private void box(int x,int y,int right,int bottom,int r){
        path.addRoundRect(x,y,right,bottom,r,r,Path.Direction.CW);
    }
    @Override public void draw(Canvas c) {
        Rect b=getBounds(); int saved=c.save();
        c.translate(b.left,b.top); c.scale(b.width()/24f,b.height()/24f);
        c.drawPath(path,pen); c.restoreToCount(saved);
    }
    @Override public int getIntrinsicWidth(){return size;}
    @Override public int getIntrinsicHeight(){return size;}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public void setAlpha(int alpha){pen.setAlpha(alpha);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){pen.setColorFilter(filter);invalidateSelf();}
}
