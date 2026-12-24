package local.twosub.cinema;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.View;
import java.util.*;
import java.util.concurrent.*;

// All sizes are in a 960 x 540 design grid. The TV can expose 720p, 1080p or 4K.
class Screen extends View {
  static final int BG = 0xff0a0e17,
      PANEL = 0xff161e2c,
      SOFT = 0xff222d40,
      INK = 0xff081c1b,
      WHITE = 0xfff7f9ff,
      DIM = 0xffabb9ca,
      MINT = 0xff61f4cc,
      GOLD = 0xffffcf79;
  final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  final Typeface bold = Typeface.create("sans-serif-medium", Typeface.NORMAL);
  final ExecutorService photos = Executors.newFixedThreadPool(5);
  final LruCache<String, Bitmap> images =
      new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        protected int sizeOf(String k, Bitmap b) {
          return b.getByteCount();
        }
      };
  final Set<String> pending = new HashSet<>();
  final Map<String, Long> failures = new HashMap<>();
  final Api api;
  Canvas c;
  int width = 960;
  float zoom = 1, offsetX, offsetY, touchX, touchY;
  final Map<RectF, Runnable> taps = new LinkedHashMap<>();
  final Rect crop = new Rect();
  final RectF dest = new RectF();
  final Path clip = new Path();
  long pulse, entrance;

  void enter() {
    entrance =
        android.animation.ValueAnimator.areAnimatorsEnabled() ? SystemClock.uptimeMillis() : 0;
  }

  float motion(long start, int duration) {
    float left = Math.max(0, 1 - (SystemClock.uptimeMillis() - start) / (float) duration);
    if (left > 0) postInvalidateOnAnimation();
    return left * left;
  }

  void focusZoom(float cx, float cy, float amount) {
    float scale = 1 + amount * (1 - motion(pulse, 220));
    c.scale(scale, scale, cx, cy);
  }

  void heart(float x, float y, float size, boolean saved, int color) {
    c.save();
    c.translate(x, y);
    c.scale(size / 24f, size / 24f);
    clip.reset();
    clip.moveTo(12, 21);
    clip.cubicTo(10, 19, 2, 13, 2, 8);
    clip.cubicTo(2, 2, 9, 1, 12, 6);
    clip.cubicTo(15, 1, 22, 2, 22, 8);
    clip.cubicTo(22, 13, 14, 19, 12, 21);
    clip.close();
    paint.setColor(color);
    paint.setStyle(saved ? Paint.Style.FILL : Paint.Style.STROKE);
    paint.setStrokeWidth(1.9f);
    c.drawPath(clip, paint);
    paint.setStyle(Paint.Style.FILL);
    c.restore();
  }

  void layoutGrid(int w, int h) {}

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    if (w <= 0 || h <= 0) return;
    layoutGrid(w, h);
    zoom = Math.min(w / (float) width, h / 540f);
    offsetX = (w - zoom * width) / 2;
    offsetY = (h - zoom * 540) / 2;
  }

  void hit(float x, float y, float w, float h, Runnable fn) {
    taps.put(new RectF(x, y, x + w, y + h), fn);
  }

  void swipe(int key) {}

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    float x = (e.getX() - offsetX) / zoom, y = (e.getY() - offsetY) / zoom;
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      touchX = x;
      touchY = y;
    }
    if (e.getActionMasked() == MotionEvent.ACTION_UP) {
      float dx = x - touchX, dy = y - touchY;
      if (Math.max(Math.abs(dx), Math.abs(dy)) > 24)
        swipe(Math.abs(dx) > Math.abs(dy) ? (dx < 0 ? 22 : 21) : (dy < 0 ? 20 : 19));
      else {
        for (Map.Entry<RectF, Runnable> entry : taps.entrySet()) {
          if (entry.getKey().contains(x, y)) {
            entry.getValue().run();
            break;
          }
        }
        performClick();
      }
      invalidate();
    }
    return true;
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }

  void animateFocus() {
    if (android.animation.ValueAnimator.areAnimatorsEnabled()) pulse = SystemClock.uptimeMillis();
  }

  Screen(Context ctx, Api api) {
    super(ctx);
    this.api = api;
    setFocusable(true);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    c = canvas;
    c.save();
    taps.clear();
    c.translate(offsetX, offsetY);
    c.scale(zoom, zoom);
    render();
    c.restore();
    c = null;
  }

  void render() {}

  void box(float x, float y, float w, float h, float r, int color) {
    paint.setColor(color);
    c.drawRoundRect(x, y, x + w, y + h, r, r, paint);
  }

  void frame(float x, float y, float w, float h, float r) {
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(3.5f);
    box(x - 3, y - 3, w + 6, h + 6, r + 3, MINT);
    paint.setStyle(Paint.Style.FILL);
  }

  void fade(float x, float y, float w, float h, int from, int to, boolean down) {
    paint.setShader(
        new LinearGradient(
            x, y, down ? x : x + w, down ? y + h : y, from, to, Shader.TileMode.CLAMP));
    box(x, y, w, h, 0, WHITE);
    paint.setShader(null);
  }

  void font(float size, boolean strong, int color) {
    paint.setTypeface(strong ? bold : Typeface.DEFAULT);
    paint.setTextSize(size);
    paint.setColor(color);
  }

  void label(String s, float x, float y, float w, float size, int color, boolean strong) {
    if (s == null || s.isEmpty() || w < 1) return;
    font(size, strong, color);
    if (paint.measureText(s) > w)
      s = TextUtils.ellipsize(s, paint, w, TextUtils.TruncateAt.END).toString();
    c.drawText(s, x, y, paint);
  }

  void center(String s, float x, float y, float w, float size, int color) {
    font(size, true, color);
    float len = paint.measureText(s);
    if (len > w) {
      s = TextUtils.ellipsize(s, paint, w, TextUtils.TruncateAt.END).toString();
      len = paint.measureText(s);
    }
    c.drawText(s, x + (w - len) / 2, y, paint);
  }

  void pill(String s, float x, float y, float w, float h, boolean on, boolean chosen) {
    box(x, y, w, h, 9, on ? MINT : chosen ? 0xff19443f : SOFT);
    center(s, x + 5, y + h / 2 + 5, w - 10, 15, on ? INK : chosen ? MINT : WHITE);
  }

  List<String> wrap(String s, int width, int size) {
    font(size, false, WHITE);
    List<String> result = new ArrayList<>();
    for (String paragraph : s.split("\n")) {
      String rest = paragraph.trim();
      if (rest.isEmpty()) result.add("");
      while (!rest.isEmpty()) {
        int n = paint.breakText(rest, true, width, null);
        if (n < rest.length()) {
          int cut = rest.lastIndexOf(' ', n);
          if (cut > 0) n = cut;
        }
        n = Math.max(n, 1);
        result.add(rest.substring(0, n));
        rest = rest.substring(n).trim();
      }
    }
    return result;
  }

  void paragraph(String s, int x, int y, int width, int size, int gap, int lines, int color) {
    List<String> parts = wrap(s, width, size);
    for (int i = 0; i < Math.min(lines, parts.size()); i++)
      label(
          parts.get(i) + (i == lines - 1 && parts.size() > lines ? "…" : ""),
          x,
          y + i * gap,
          width,
          size,
          color,
          false);
  }

  void picture(String url, float x, float y, float w, float h) {
    picture(url, x, y, w, h, 255);
  }

  void picture(String url, float x, float y, float w, float h, int alpha) {
    if (!url.startsWith("https://")) return;
    Bitmap image = images.get(url);
    if (image == null) {
      if (photos.isShutdown()
          || failures.getOrDefault(url, 0L) > System.currentTimeMillis()
          || !pending.add(url)) return;
      photos.execute(
          () -> {
            try {
              byte[] data = api.read(url, false);
              BitmapFactory.Options opts = new BitmapFactory.Options();
              opts.inJustDecodeBounds = true;
              BitmapFactory.decodeByteArray(data, 0, data.length, opts);
              opts.inJustDecodeBounds = false;
              opts.inSampleSize = 1;
              while (opts.outWidth / opts.inSampleSize > 1920
                  || opts.outHeight / opts.inSampleSize > 1280) opts.inSampleSize *= 2;
              opts.inPreferredConfig = Bitmap.Config.RGB_565;
              Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
              if (b == null) throw new IllegalArgumentException();
              images.put(url, b);
            } catch (Exception e) {
              post(() -> failures.put(url, System.currentTimeMillis() + 15000));
            } finally {
              post(
                  () -> {
                    pending.remove(url);
                    invalidate();
                  });
            }
          });
      return;
    }
    if (alpha == 0) return;
    float scale = Math.max(w / image.getWidth(), h / image.getHeight());
    int dx = Math.max(0, (int) ((image.getWidth() - w / scale) / 2)),
        dy = Math.max(0, (int) ((image.getHeight() - h / scale) / 2));
    paint.setColor(WHITE);
    paint.setAlpha(alpha);
    crop.set(dx, dy, image.getWidth() - dx, image.getHeight() - dy);
    dest.set(x, y, x + w, y + h);
    c.drawBitmap(image, crop, dest, paint);
    paint.setAlpha(255);
  }

  void poster(Api.Title t, int x, int y, int w, int h, boolean on, boolean saved, float progress) {
    c.save();
    if (on) focusZoom(x + w / 2f, y + h / 2f, .034f);
    clip.reset();
    clip.addRoundRect(x, y, x + w, y + h, 9, 9, Path.Direction.CW);
    c.save();
    c.clipPath(clip);
    box(x, y, w, h, 0, PANEL);
    picture(t.poster, x, y, w, h);
    fade(x, y + h - 89, w, 89, 0x00070a12, 0xff060910, true);
    fade(x, y + h - 55, w, 55, 0x00070a12, 0xe6060910, true);
    if (!t.level.isEmpty()) {
      box(x + 7, y + 7, 31, 20, 5, 0xf00c1620);
      center(
          t.level,
          x + 7,
          y + 22,
          31,
          13,
          t.level.startsWith("A") ? MINT : t.level.startsWith("B") ? GOLD : 0xffff9a99);
    }
    if (saved && !t.locked()) {
      box(x + w - 30, y + 7, 23, 21, 5, 0xf00c1620);
      heart(x + w - 27, y + 9, 17, true, 0xffff829f);
    } else if (t.locked()) {
      String badge = "Вход";
      int bw = 43;
      box(x + w - bw - 6, y + 7, bw, 20, 5, 0xf00c1620);
      center(badge, x + w - bw - 6, y + 21, bw, 12, saved ? MINT : WHITE);
    }
    label(t.name, x + 9, y + h - 26, w - 16, 15, WHITE, true);
    int comma = t.meta.indexOf(',');
    String year = comma < 0 ? t.meta : t.meta.substring(0, comma);
    label(year + (t.series() ? "  ·  Сериал" : ""), x + 9, y + h - 9, w - 16, 12, DIM, false);
    if (progress > 0) box(x, y + h - 3, w * progress, 3, 1, MINT);
    c.restore();
    if (on) frame(x, y, w, h, 9);
    c.restore();
  }
}
