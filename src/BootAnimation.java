// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.animation.ValueAnimator;
import android.content.res.Resources;
import android.graphics.*;

/** Only the real guest readiness signal dismisses the runtime splash. */
final class BootAnimation {
    static final float WIDTH = 200, TOP = -100, BOTTOM = 100, INTRO = .62f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Bitmap icon;
    private final RectF rect = new RectF();
    BootAnimation(Resources res) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = 2;
        icon = BitmapFactory.decodeResource(res, R.drawable.aios, opts);
    }
    void draw(Canvas c, float x, float y, float unit, float t) {
        float f = ValueAnimator.areAnimatorsEnabled() ? Math.min(1, Math.max(0, t / INTRO)) : 1;
        float half = unit * (94 + 6 * f);
        rect.set(x-half,y-half,x+half,y+half);
        c.drawColor(0xff050b1d);
        paint.setAlpha((int)(150+105*f));
        c.drawBitmap(icon, null, rect, paint);
    }
}
