// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.*;
import android.view.View;

/** Teal and blue light trails come together as the mark appears. All geometry is
 * in local units. Both the home view and the runtime use this renderer. */
final class BootAnimation {
    static final float WIDTH=200, TOP=-100, BOTTOM=100, INTRO=1.68f;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds=new RectF(-100,-100,100,100);
    private final Bitmap icon;
    private final Shader halo=new RadialGradient(0,0,162,0x922582bc,0x002582bc,Shader.TileMode.CLAMP);
    private final Shader gleam=new LinearGradient(-36,0,36,0,
        new int[]{0x00ffffff,0x98ffffff,0x00ffffff},null,Shader.TileMode.CLAMP);
    private final PorterDuffXfermode atop=new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP);
    private final Matrix matrix=new Matrix();

    BootAnimation(Resources res) {
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inSampleSize=2;
        icon=BitmapFactory.decodeResource(res,R.drawable.aios,opts);
    }
    static boolean enabled() {return ValueAnimator.areAnimatorsEnabled();}
    private static float limit(float t){return Math.max(0,Math.min(1,t));}
    private static float smooth(float t){t=limit(t);return t*t*(3-2*t);}
    private void trail(Canvas c,float t,int side,int color) {
        paint.setColor(color);
        for(int i=0;i<42;i++){
            float age=i/42f, u=t-age*.22f;
            if(u<=0||u>=1) continue;
            double angle=3.8*u-.48;
            float r=123*(1-smooth((u-.42f)/.58f));
            float z=(float)Math.sin(angle);
            float x=side*r*(float)Math.cos(angle);
            float y=side*r*.64f*z;
            float radius=(1-age)*(3.1f+1.2f*z);
            float alpha=(1-age)*smooth(u*5)*smooth((1-u)*3);
            paint.setAlpha((int)(alpha*26)); c.drawCircle(x,y,3*radius,paint);
            paint.setAlpha((int)(alpha*244)); c.drawCircle(x,y,radius,paint);
        }
    }
    void draw(Canvas c,float x,float y,float unit,float t) {
        c.drawColor(0xff050b1d);
        mark(c,x,y,unit,t);
    }
    private void mark(Canvas c,float x,float y,float unit,float t) {
        if(!enabled()) t=INTRO;
        int saved=c.save();
        c.translate(x,y);c.scale(unit,unit);
        float appear=smooth((t-.15f)/.58f);
        paint.setShader(halo);paint.setAlpha((int)(100+95*appear+55*Math.sin(Math.PI*limit(t/INTRO))));
        c.drawCircle(0,0,162,paint);paint.setShader(null);
        if(t<1.05f) {
            trail(c,t/.82f,1,0xff45daff);
            trail(c,t/.82f,-1,0xff56ffb5);
        }
        if(appear>0) {
            float pulse=1-.16f*(1-appear)+.025f*(float)Math.sin(Math.PI*smooth((t-.5f)/.54f));
            c.scale(pulse,pulse);
            float sweep=(t-.64f)/.86f;
            boolean shine=sweep>0&&sweep<1;
            if(shine)c.saveLayer(bounds,null);
            paint.setAlpha((int)(255*appear));c.drawBitmap(icon,null,bounds,paint);
            if(shine){
                matrix.setRotate(22);
                matrix.postTranslate(-190+380*sweep,0);
                gleam.setLocalMatrix(matrix);
                paint.setShader(gleam);paint.setXfermode(atop);c.drawRect(bounds,paint);
                paint.setShader(null);paint.setXfermode(null);
                c.restore();
            }
        }
        c.restoreToCount(saved);
    }

    static final class Mark extends View {
        private final BootAnimation art;
        private float seconds=INTRO;
        private ValueAnimator intro;
        Mark(Context c) {
            super(c);
            art=new BootAnimation(getResources());
            setContentDescription("Replay AIOS animation");
            setOnClickListener(v->play());
            setFocusable(true);
        }
        void play() {
            if(intro!=null) intro.cancel();
            if(!enabled()){seconds=INTRO;invalidate();return;}
            intro=ValueAnimator.ofFloat(0,INTRO);
            intro.setInterpolator(null);
            intro.setDuration((long)(1000*INTRO));
            intro.addUpdateListener(a->{seconds=(float)a.getAnimatedValue();invalidate();});
            intro.start();
        }
        @Override protected void onDetachedFromWindow() {
            if(intro!=null) intro.cancel();
            seconds=INTRO;
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(Canvas canvas) {
            art.mark(canvas,getWidth()/2f,getHeight()/2f,getHeight()/270f,seconds);
        }
    }
}
