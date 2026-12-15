// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.graphics.*;
import android.text.SpannableString;
import android.text.style.ReplacementSpan;
import android.widget.TextView;

/** Inline artwork scales with the surrounding text and is independent of emoji fonts. */
final class Signature extends ReplacementSpan {
    private final boolean flag;
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path heart=new Path();
    private Signature(boolean flag) {
        this.flag=flag;
        heart.moveTo(12,21);
        heart.cubicTo(9,19,1,13,1,7.5f);
        heart.cubicTo(1,1.3f,8,-.5f,12,5);
        heart.cubicTo(16,-.5f,23,1.3f,23,7.5f);
        heart.cubicTo(23,13,15,19,12,21);
    }
    static void apply(TextView label) {
        SpannableString s=new SpannableString("Made in India \ufffc with \ufffc by Purpledrops");
        int i=s.toString().indexOf('\ufffc'), j=s.toString().lastIndexOf('\ufffc');
        s.setSpan(new Signature(true),i,i+1,33);
        s.setSpan(new Signature(false),j,j+1,33);
        label.setText(s);
        label.setContentDescription("Made in India with love by Purpledrops");
    }
    @Override public int getSize(Paint p,CharSequence t,int a,int b,Paint.FontMetricsInt fm) {
        return Math.round(p.getTextSize()*(flag?1.5f:1));
    }
    @Override public void draw(Canvas c,CharSequence t,int a,int b,float x,int top,int y,int bottom,Paint p) {
        float unit=p.getTextSize()/24;
        int saved=c.save();
        c.translate(x,y+(p.ascent()+p.descent())*.5f-unit*12);
        c.scale(unit,unit);
        if(flag) {
            brush.setStyle(Paint.Style.FILL);
            brush.setColor(0xffff9933);c.drawRect(0,0,36,8,brush);
            brush.setColor(Color.WHITE);c.drawRect(0,8,36,16,brush);
            brush.setColor(0xff138808);c.drawRect(0,16,36,24,brush);
            c.translate(18,12);
            brush.setColor(0xff000080);c.drawCircle(0,0,.8f,brush);
            brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(.42f);
            c.drawCircle(0,0,3.5f,brush);
            brush.setStrokeWidth(.21f);
            for(int i=0;i<24;i++){c.drawLine(0,0,0,3.5f,brush);c.rotate(15);}
        } else {
            brush.setColor(0xfff2435f);c.drawPath(heart,brush);
        }
        c.restoreToCount(saved);
    }
}
