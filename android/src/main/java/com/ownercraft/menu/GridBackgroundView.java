package com.ownercraft.menu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

public final class GridBackgroundView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    public GridBackgroundView(Context context) {
        this(context, null);
    }

    public GridBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        gridPaint.setStrokeWidth(Math.max(1f, 0.75f * density));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (width == 0 || height == 0) {
            return;
        }
        float span = Math.max(width, height);

        paint.setShader(new LinearGradient(0, 0, width, height,
                Color.rgb(9, 23, 27), Color.rgb(5, 10, 15), Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint);

        paint.setShader(new RadialGradient(width * 0.88f, height * 0.05f, span * 0.6f,
                new int[]{Color.argb(58, 69, 224, 139), Color.argb(0, 69, 224, 139)},
                null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint);

        paint.setShader(new RadialGradient(width * 0.05f, height * 0.85f, span * 0.5f,
                new int[]{Color.argb(34, 56, 140, 190), Color.argb(0, 56, 140, 190)},
                null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(null);

        float step = 28f * density;
        gridPaint.setColor(Color.argb(14, 150, 220, 200));
        for (float x = 0; x < width; x += step) {
            canvas.drawLine(x, 0, x, height, gridPaint);
        }
        for (float y = 0; y < height; y += step) {
            canvas.drawLine(0, y, width, y, gridPaint);
        }
    }
}
