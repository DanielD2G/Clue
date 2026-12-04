package com.clue.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * CLUE: background of the connecting screen (DroidDeck's loading layout, 4.webp): a dim grid of
 * portrait tiles tilted by -12 degrees over the dark background, filled with the app's box art
 * when it is cached, plain dark tiles otherwise. Static: it only draws when the view's display
 * list is rebuilt (layout, or once when the art arrives), never per frame.
 */
public final class ConnectingTilesDrawable extends Drawable {
    private static final int BG = 0xFF0A0B0D;
    private static final int TILE = 0x1AF2F4F7;     // plain tile: text colour at 10%
    private static final int ART_ALPHA = 64;        // box art at 25%
    private static final float ANGLE = -12f;
    // Tile size and gap in dp (DroidDeck's tiles are about 135x190 with a 10 gap)
    private static final float TILE_W = 132, TILE_H = 184, GAP = 12, RADIUS = 12;

    private final float dp;
    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint scrimPaint = new Paint();
    private final RectF tile = new RectF();
    private Bitmap art;
    private BitmapShader artShader;

    public ConnectingTilesDrawable(float density) {
        dp = density;
        tilePaint.setColor(TILE);
        artPaint.setAlpha(ART_ALPHA);
    }

    /** The app's box art, or null for plain tiles. Call on the UI thread. */
    public void setArt(Bitmap bitmap) {
        art = bitmap;
        if (bitmap != null) {
            artShader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            artPaint.setShader(artShader);
        } else {
            artShader = null;
            artPaint.setShader(null);
        }
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect b) {
        super.onBoundsChange(b);
        // Darken the bottom quarter so the footer reads over the tiles
        scrimPaint.setShader(new LinearGradient(0, b.top + b.height() * 0.6f, 0, b.bottom,
                0x000A0B0D, 0xE60A0B0D, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        canvas.drawColor(BG);

        float tw = TILE_W * dp, th = TILE_H * dp, gap = GAP * dp, r = RADIUS * dp;
        float cx = b.exactCenterX(), cy = b.exactCenterY();
        float half = (float) Math.hypot(b.width(), b.height()) / 2f + th;

        canvas.save();
        canvas.rotate(ANGLE, cx, cy);
        int cols = (int) Math.ceil(2 * half / (tw + gap));
        int rows = (int) Math.ceil(2 * half / (th + gap)) + 1;
        float x0 = cx - cols * (tw + gap) / 2f;
        float y0 = cy - rows * (th + gap) / 2f;
        for (int c = 0; c < cols; c++) {
            // stagger every other column by half a tile, like DroidDeck's wall
            float stagger = (c & 1) == 0 ? 0 : (th + gap) / 2f;
            float left = x0 + c * (tw + gap);
            for (int row = 0; row < rows; row++) {
                float top = y0 + row * (th + gap) - stagger;
                tile.set(left, top, left + tw, top + th);
                if (artShader != null) {
                    // Draw in bitmap space (centre-crop) so the shader never changes mid-draw
                    float aw = art.getWidth(), ah = art.getHeight();
                    float s = Math.max(tw / aw, th / ah);
                    float cw = tw / s, ch = th / s;
                    canvas.save();
                    canvas.translate(left, top);
                    canvas.scale(s, s);
                    canvas.translate(-(aw - cw) / 2f, -(ah - ch) / 2f);
                    tile.set((aw - cw) / 2f, (ah - ch) / 2f, (aw + cw) / 2f, (ah + ch) / 2f);
                    canvas.drawRoundRect(tile, r / s, r / s, artPaint);
                    canvas.restore();
                } else {
                    canvas.drawRoundRect(tile, r, r, tilePaint);
                }
            }
        }
        canvas.restore();

        canvas.drawRect(b, scrimPaint);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
