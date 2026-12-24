package local.twosub.cinema;

import static android.view.KeyEvent.*;
import static local.twosub.cinema.Screen.*;

import android.graphics.Color;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.view.*;
import android.widget.FrameLayout;
import java.util.*;
import java.util.regex.*;
import org.json.JSONObject;

final class Player extends FrameLayout implements SurfaceHolder.Callback {
  final MainActivity host;
  final int id;
  final String name;
  final JSONObject data;
  final SurfaceView surface;
  final Controls overlay;
  MediaPlayer media;
  boolean ready, closed, playing, wasPlaying;
  int dialog = -1;
  int pos, duration, mode, captionIndex;
  String error = "";
  long showUntil, lastSave;
  List<Cue> cues = Collections.emptyList();
  static final String[] modes = {"Двойные", "Оригинал", "Русские", "Выключены"};

  Player(MainActivity a, int id, String name, JSONObject data) {
    super(a);
    host = a;
    this.id = id;
    this.name = name;
    this.data = data;
    setBackgroundColor(Color.BLACK);
    setKeepScreenOn(true);
    surface = new SurfaceView(a);
    surface.getHolder().addCallback(this);
    addView(surface);
    overlay = new Controls();
    addView(overlay);
    mode = a.prefs.getInt("subs", 0);
    loadCaptions();
    post(tick);
  }

  void loadCaptions() {
    host.work.execute(
        () -> {
          try {
            String url = data.optString("double");
            if (!url.startsWith("https://")) throw new IllegalArgumentException();
            List<Cue> result = Cue.parse(host.api.text(url));
            if (result.isEmpty()) throw new IllegalArgumentException();
            post(
                () -> {
                  cues = result;
                  overlay.invalidate();
                });
          } catch (Exception e) {
            post(
                () -> {
                  overlay.notice = "Для этого видео двойные субтитры недоступны";
                  show();
                });
          }
        });
  }

  @Override
  public void surfaceCreated(SurfaceHolder holder) {
    if (closed) return;
    try {
      media = new MediaPlayer();
      media.setDisplay(holder);
      media.setOnVideoSizeChangedListener(
          (m, w, h) -> {
            if (w > 0 && h > 0 && getWidth() > 0) {
              float ratio = Math.min(getWidth() / (float) w, getHeight() / (float) h);
              surface.setLayoutParams(
                  new LayoutParams(Math.round(w * ratio), Math.round(h * ratio), Gravity.CENTER));
            }
          });
      media.setOnErrorListener(
          (m, what, extra) -> {
            fail();
            return true;
          });
      media.setOnPreparedListener(
          m -> {
            if (closed || m != media) return;
            ready = true;
            duration = m.getDuration();
            if (duration <= 0) duration = data.optInt("duration") * 1000;
            pos = host.prefs.getInt("pos" + id, 0);
            if (pos > 0 && pos < duration - 12000) m.seekTo(pos);
            if (host.hasWindowFocus()) resume();
            else setKeepScreenOn(false);
            show();
          });
      media.setOnCompletionListener(
          m -> {
            if (!ready || closed) return;
            pos = 0;
            save();
            host.closePlayer();
          });
      Map<String, String> headers = new HashMap<>();
      headers.put("Referer", Api.SITE + "/");
      headers.put("Origin", Api.SITE);
      media.setDataSource(host, android.net.Uri.parse(data.getString("video")), headers);
      media.prepareAsync();
    } catch (Exception e) {
      fail();
    }
  }

  void fail() {
    ready = false;
    playing = false;
    setKeepScreenOn(false);
    error = "Не удалось воспроизвести видео";
    overlay.invalidate();
  }

  @Override
  public void surfaceChanged(SurfaceHolder h, int f, int w, int x) {}

  @Override
  public void surfaceDestroyed(SurfaceHolder h) {
    stop();
  }

  void show() {
    showUntil = SystemClock.elapsedRealtime() + 3800;
    overlay.invalidate();
  }

  void save() {
    host.prefs
        .edit()
        .putInt("pos" + id, pos < 3000 || pos >= duration - 10000 ? 0 : pos)
        .putInt("dur" + id, duration)
        .apply();
    lastSave = SystemClock.elapsedRealtime();
  }

  void resume() {
    if (!ready) return;
    try {
      media.start();
      playing = true;
      setKeepScreenOn(true);
      host.playing(id);
      show();
    } catch (Exception e) {
      fail();
    }
  }

  void pause() {
    if (!ready) return;
    if (playing) {
      media.pause();
      playing = false;
      save();
    }
    setKeepScreenOn(false);
    show();
  }

  void stop() {
    if (media != null) {
      if (ready) save();
      ready = playing = false;
      media.release();
      media = null;
    }
  }

  void release() {
    closed = true;
    removeCallbacks(tick);
    stop();
    overlay.photos.shutdownNow();
  }

  final Runnable tick =
      new Runnable() {
        public void run() {
          if (closed) return;
          if (ready && playing) {
            try {
              pos = media.getCurrentPosition();
            } catch (Exception e) {
              fail();
            }
            if (SystemClock.elapsedRealtime() - lastSave > 8000) save();
          }
          overlay.invalidate();
          postDelayed(this, 160);
        }
      };

  boolean back() {
    if (dialog < 0) return false;
    dialog = -1;
    if (wasPlaying) resume();
    else show();
    return true;
  }

  void key(int k, boolean ok) {
    if (!ready) {
      if (ok && !error.isEmpty()) host.closePlayer();
      return;
    }
    if (k == KEYCODE_MEDIA_NEXT && host.title.series()) {
      host.nextEpisode(id);
      return;
    }
    if (dialog >= 0) {
      if (k == 19 || k == 20)
        dialog = Math.max(0, Math.min(cues.size() - 1, dialog + (k == 19 ? -1 : 1)));
      if (ok) {
        pos = cues.get(dialog).start;
        media.seekTo(pos, MediaPlayer.SEEK_CLOSEST);
        dialog = -1;
        resume();
      }
      overlay.invalidate();
      return;
    }
    if (ok || k == KEYCODE_MEDIA_PLAY_PAUSE) {
      if (playing) pause();
      else resume();
    } else if (k == KEYCODE_MEDIA_PLAY) resume();
    else if (k == KEYCODE_MEDIA_PAUSE) pause();
    else if (k == 21 || k == 22 || k == 89 || k == 90) {
      pos =
          Math.min(
              Math.max(0, duration - 1000),
              Math.max(0, pos + ((k == 21 || k == 89) ? -10000 : 10000)));
      media.seekTo(pos, MediaPlayer.SEEK_CLOSEST);
    } else if (k == 20) {
      mode = (mode + 1) % 4;
      host.prefs.edit().putInt("subs", mode).apply();
    } else if (k == 19 && !cues.isEmpty()) {
      wasPlaying = playing;
      pause();
      dialog = captionIndex;
    }
    show();
  }

  static String time(int ms) {
    int n = ms / 1000;
    return String.format(Locale.ROOT, "%d:%02d:%02d", n / 3600, n / 60 % 60, n % 60);
  }

  final class Controls extends Screen {
    String notice = "";

    Controls() {
      super(host, host.api);
    }

    @Override
    void swipe(int k) {
      key(k, false);
    }

    @Override
    void render() {
      if (dialog < 0) {
        if (ready && (!playing || SystemClock.elapsedRealtime() < showUntil)) {
          hit(640, 450, 320, 90, () -> key(20, false));
          hit(480, 450, 160, 90, () -> key(19, false));
          hit(360, 450, 60, 90, () -> key(21, false));
          hit(420, 450, 60, 90, () -> key(22, false));
        }
        hit(0, 0, 960, 540, () -> key(23, true));
      }
      if (!ready) {
        center(error.isEmpty() ? "Открываем видео…" : error, 20, 260, 920, 23, WHITE);
        center("Назад   К фильму", 20, 310, 920, 16, DIM);
        return;
      }
      if (dialog >= 0) {
        box(0, 0, 960, 540, 0, 0xd809101b);
        label("Диалоги", 40, 50, 400, 28, WHITE, true);
        label(
            "↑ ↓   Строка       ОК   Слушать отсюда       Назад   Закрыть",
            420,
            47,
            520,
            16,
            DIM,
            false);
        int start = Math.max(0, Math.min(dialog - 2, cues.size() - 5));
        for (int i = start; i < Math.min(cues.size(), start + 5); i++) {
          Cue line = cues.get(i);
          int y = 76 + 87 * (i - start);
          final int target = i;
          hit(
              34,
              y,
              892,
              80,
              () -> {
                dialog = target;
                key(23, true);
              });
          boolean active = dialog == i;
          if (active) {
            box(34, y, 892, 80, 10, 0xff15343a);
            frame(34, y, 892, 80, 10);
          }
          label(time(line.start), 48, y + 47, 92, 16, active ? MINT : DIM, true);
          label(line.orig, 145, y + 32, 760, 19, WHITE, true);
          label(line.ru, 145, y + 60, 760, 18, GOLD, false);
        }
        return;
      }
      boolean shown = !playing || SystemClock.elapsedRealtime() < showUntil;
      if (!cues.isEmpty()) {
        while (captionIndex > 0 && cues.get(captionIndex).start > pos) captionIndex--;
        while (captionIndex + 1 < cues.size() && cues.get(captionIndex + 1).start <= pos)
          captionIndex++;
        Cue cue = cues.get(captionIndex);
        int visible = Cue.displayMode(mode, playing);
        if (visible != 3 && cue.start <= pos && pos < cue.end) {
          int y = shown ? 402 : 478;
          if (visible != 1) y = subtitle(cue.ru, y, GOLD);
          if (visible != 2) subtitle(cue.orig, y, WHITE);
        }
      }
      if (shown) {
        fade(0, 0, 960, 106, 0xc5000000, 0x00000000, true);
        label(name, 31, 43, 890, 20, WHITE, true);
        if (!notice.isEmpty()) label(notice, 31, 76, 860, 16, GOLD, false);
        fade(0, 413, 960, 127, 0x00000000, 0xff02040b, true);
        box(34, 448, 892, 4, 2, SOFT);
        box(34, 448, 892f * pos / Math.max(1, duration), 4, 2, MINT);
        label(
            (playing ? "Ⅱ   Пауза" : "▶   Смотреть")
                + "     "
                + time(pos)
                + "  /  "
                + time(duration),
            34,
            493,
            406,
            17,
            WHITE,
            true);
        label("←  10 с  →       ↑   Диалоги", 376, 493, 250, 17, WHITE, true);
        label("↓   Субтитры   ·   " + modes[mode], 640, 493, 302, 17, MINT, true);
      }
    }

    int subtitle(String text, int y, int color) {
      if (text.isEmpty()) return y;
      List<String> lines = wrap(text, 838, 24);
      for (int i = lines.size() - 1; i >= 0; i--) {
        font(24, true, color);
        float w = Math.min(884, paint.measureText(lines.get(i)) + 24);
        box((960 - w) / 2, y - 25, w, 32, 5, 0xc0000000);
        center(lines.get(i), 36, y, 888, 24, color);
        y -= 33;
      }
      return y;
    }
  }
}
