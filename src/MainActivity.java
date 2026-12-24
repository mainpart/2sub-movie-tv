package local.twosub.cinema;

import static android.view.KeyEvent.*;
import static local.twosub.cinema.Api.*;
import static local.twosub.cinema.Filters.*;
import static local.twosub.cinema.Screen.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class MainActivity extends Activity {
  final Api api = new Api();
  final ExecutorService work = Executors.newFixedThreadPool(3);
  final Handler handler = new Handler(Looper.getMainLooper());
  SharedPreferences prefs;
  FrameLayout root;
  Home home;
  Player player;
  static final String[] tabs = {
    "Каталог", "Фильмы", "Сериалы", "Анимация", "Моё", "Поиск", "Войти"
  };
  final Filters filters = new Filters();
  int editing = -1;
  List<Title> preview = Collections.emptyList();
  int section, tab, band = 2, chip, index, first, page, task, action;
  boolean more, loading, login, english;
  String query = "", message = "", toast = "";
  List<Title> items = new ArrayList<>();
  final LinkedHashMap<Integer, Title> saved = new LinkedHashMap<>(),
      history = new LinkedHashMap<>();
  Title title;
  Detail detail;
  int panel = -1, option, scroll;
  Runnable previousPanel;
  final Deque<Runnable> related = new ArrayDeque<>();
  int cols = 6, actor, actorFirst, filmIndex, filmFirst;
  boolean inCast;
  List<Title> filmography;
  int shot, nextShot;
  long transition;
  final Runnable rotate =
      () -> {
        if (detail != null
            && panel < 0
            && player == null
            && home.isShown()
            && hasWindowFocus()
            && !loading) {
          nextShot = (nextShot + 1) % detail.frames.size();
          if (nextShot == shot) nextShot = (nextShot + 1) % detail.frames.size();
          transition = 0;
          home.invalidate();
        }
        scheduleRotation();
      };

  void scheduleRotation() {
    handler.removeCallbacks(rotate);
    if (detail != null
        && detail.frames.size() > 1
        && player == null
        && panel < 0
        && android.animation.ValueAnimator.areAnimatorsEnabled()) handler.postDelayed(rotate, 8000);
  }

  void openRelated(Title next) {
    if (next.locked()) {
      open(next);
      return;
    }
    Title origin = title;
    Detail data = detail;
    int a = action,
        person = actor,
        start = actorFirst,
        position = filmIndex,
        top = filmFirst,
        overlay = panel,
        frame = shot;
    List<Title> films = filmography;
    boolean en = english, cast = inCast;
    if (related.size() == 12) related.removeLast();
    related.push(
        () -> {
          title = origin;
          detail = data;
          action = a;
          actor = person;
          actorFirst = start;
          filmIndex = position;
          filmFirst = top;
          panel = overlay;
          filmography = films;
          inCast = cast;
          english = en;
          shot = nextShot = frame;
          scheduleRotation();
          home.invalidate();
        });
    panel = -1;
    open(next);
  }

  void actorFilms() {
    if (loading) return;
    Api.Person person = detail.cast.get(actor);
    request(() -> api.films(person), this::showGrid);
  }

  void showGrid(List<Title> films) {
    filmography = films;
    filmIndex = filmFirst = 0;
    panel = 3;
    scheduleRotation();
    home.enter();
  }

  List<String> options, textLines;
  final List<String[]> studyRows = new ArrayList<>();
  String panelTitle;
  Selector choose;
  Bitmap qr;
  String code = "";

  interface Selector {
    void accept(int position);
  }

  interface Receive<T> {
    void accept(T result) throws Exception;
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = getSharedPreferences("cinema", MODE_PRIVATE);
    restoreCookies();
    restore("saved", saved);
    restore("history", history);
    root = new FrameLayout(this);
    home = new Home();
    root.addView(home);
    setContentView(root);
    home.requestFocus();
    load(false);
  }

  void restore(String key, Map<Integer, Title> target) {
    try {
      JSONArray array = new JSONArray(prefs.getString(key, "[]"));
      for (int i = 0; i < array.length(); i++) {
        Title t = Title.load(array.getJSONObject(i));
        target.put(t.id, t);
      }
    } catch (Exception ignored) {
    }
  }

  void store(String key, Map<Integer, Title> source) {
    try {
      JSONArray a = new JSONArray();
      for (Title t : source.values()) a.put(t.save());
      prefs.edit().putString(key, a.toString()).apply();
    } catch (Exception e) {
      say("Не удалось сохранить список");
    }
  }

  void restoreCookies() {
    try {
      JSONArray a = new JSONArray(prefs.getString("session", "[]"));
      for (int i = 0; i < a.length(); i++) {
        JSONObject j = a.getJSONObject(i);
        long left = j.getLong("until") - System.currentTimeMillis() / 1000;
        if (left <= 0) continue;
        HttpCookie cookie = new HttpCookie(j.getString("name"), j.getString("value"));
        cookie.setPath(j.getString("path"));
        cookie.setDomain("2sub.movie");
        cookie.setVersion(0);
        cookie.setSecure(true);
        cookie.setMaxAge(left);
        api.cookies.getCookieStore().add(URI.create(SITE), cookie);
        if (cookie.getName().startsWith("wordpress_logged_in")) login = true;
      }
    } catch (Exception ignored) {
    }
  }

  void saveLogin() throws Exception {
    JSONArray a = new JSONArray();
    for (HttpCookie cookie : api.cookies.getCookieStore().getCookies()) {
      if (cookie.hasExpired()
          || cookie.getDomain() == null
          || !cookie.getDomain().matches("[.]?2sub[.]movie")) continue;
      if (cookie.getName().startsWith("wordpress_logged_in")) login = true;
      if (cookie.getMaxAge() <= 0) continue;
      a.put(
          new JSONObject()
              .put("name", cookie.getName())
              .put("value", cookie.getValue())
              .put("path", cookie.getPath() == null ? "/" : cookie.getPath())
              .put("until", System.currentTimeMillis() / 1000 + cookie.getMaxAge()));
    }
    prefs.edit().putString("session", a.toString()).apply();
  }

  void say(String s) {
    toast = s;
    home.invalidate();
    handler.postDelayed(
        () -> {
          if (toast == s) {
            toast = "";
            home.invalidate();
          }
        },
        2600);
  }

  void cancel() {
    task++;
    loading = false;
  }

  <T> void request(Callable<T> call, Receive<T> done) {
    int token = ++task;
    loading = true;
    message = "";
    home.invalidate();
    work.execute(
        () -> {
          try {
            T result = call.call();
            handler.post(
                () -> {
                  if (task != token || isDestroyed()) return;
                  loading = false;
                  try {
                    done.accept(result);
                  } catch (Exception e) {
                    failed(e);
                  }
                  home.invalidate();
                });
          } catch (Exception e) {
            handler.post(
                () -> {
                  if (task == token && !isDestroyed()) {
                    loading = false;
                    failed(e);
                  }
                });
          }
        });
  }

  void failed(Exception e) {
    message =
        e instanceof java.io.IOException
                && e.getMessage() != null
                && e.getMessage().matches(".*[А-Яа-я].*")
            ? e.getMessage()
            : "Не удалось загрузить данные. Проверьте сеть";
    if (title != null && detail == null) {
      title = null;
      if (!related.isEmpty()) {
        say(message);
        related.pop().run();
        return;
      }
    }
    if (!login && title != null && detail != null && message.contains("доступ")) {
      pair();
      return;
    }
    preview = Collections.emptyList();
    if (!items.isEmpty() || panel != -1) say(message);
    home.invalidate();
  }

  void load(boolean append) {
    cancel();
    message = "";
    boolean live = !append && panel == 0 && editing >= 0;
    if (!live) preview = Collections.emptyList();
    else if (!items.isEmpty()) preview = items;
    if (!append) {
      first = index = page = 0;
      items = new ArrayList<>();
      more = false;
      band = 2;
    }
    if (section == 4) {
      items.addAll((chip == 1 ? history : saved).values());
      Collections.reverse(items);

      if (items.isEmpty()) {
        message = chip == 1 ? "Вы ещё не начинали просмотр" : "Нажмите сердечко в карточке фильма";
        band = 1;
      }
      home.invalidate();
      return;
    }
    int next = page + 1;
    String f = filters.query(), q = query;
    Runnable fetch =
        () ->
            request(
                () -> q.isEmpty() ? api.catalog(f, next) : api.search(q),
                p -> {
                  preview = Collections.emptyList();
                  items.addAll(p.titles);

                  page = next;
                  more = p.more;
                  if (items.isEmpty()) {
                    message = "Ничего не найдено. Измените условия поиска";
                    band = 1;
                  }
                });
    if (live) {
      int generation = task;
      loading = true;
      handler.postDelayed(
          () -> {
            if (generation == task) fetch.run();
          },
          160);
    } else fetch.run();
  }

  void reveal(int pos) {
    if (pos < 0 || pos >= items.size()) return;
    index = pos;
    first = gridStart(index, first);
    if (more && !loading && index >= items.size() - 2 * cols) load(true);
  }

  int gridStart(int pos, int start) {
    int row = pos / cols;
    return Math.max(row - 1, Math.min(row, start / cols)) * cols;
  }

  void open(Title t) {
    if (t.locked()) {
      if (login) {
        say("Доступ ограничен. Проверьте профиль на 2SUB");
        return;
      }
      pair();
      return;
    }
    title = t;
    detail = null;
    action = 0;
    english = false;
    actor = actorFirst = shot = nextShot = 0;
    inCast = false;
    filmography = null;
    scheduleRotation();
    request(
        () -> api.detail(t),
        d -> {
          detail = d;
          home.enter();
          scheduleRotation();
        });
  }

  void favorite(Title t) {
    if (saved.remove(t.id) == null) {
      saved.put(t.id, t);
      say("Добавлено в «Моё» на телевизоре");
    } else say("Убрано из «Моего»");
    store("saved", saved);
  }

  void list(String heading, List<String> labels, int selected, Selector callback) {
    previousPanel = null;
    editing = -1;
    panel = 0;
    home.enter();
    panelTitle = heading;
    options = labels;
    option = Math.max(0, Math.min(selected, labels.size() - 1));
    choose = callback;
  }

  void info(String heading, String body) {
    panel = 1;
    panelTitle = heading;
    textLines = home.wrap(body.trim(), 744, 19);
    scroll = 0;
  }

  void filterList(int which) {
    int current = filters.selected[which];
    list(
        groups[which],
        Arrays.asList(choices[which]),
        which == 3 ? current : Filters.first(current),
        n -> {
          int value = which == 3 ? n : toggle(which, filters.selected[which], n);
          if (value == filters.selected[which] && message.isEmpty() && which != 3) return;
          filters.selected[which] = value;
          if (which == 4) {
            section = tab = Integer.bitCount(value) == 1 ? Filters.first(value) : 0;
          }
          query = "";
          load(false);
        });
    if (which != 3) editing = which;
  }

  void side() {
    if (section == 4) {
      band = 1;
      return;
    }
    if (!query.isEmpty()) {
      chip = 0;
      band = 1;
      return;
    }
    List<String> l = new ArrayList<>();
    for (int i = 0; i < groups.length; i++) l.add(groups[i] + "    ·    " + filters.name(i));
    l.add("Сбросить фильтры");
    l.add("Поиск по названию");
    list(
        "Фильтры",
        l,
        0,
        i -> {
          if (i < groups.length) {
            filterList(i);
            previousPanel =
                () -> {
                  side();
                  option = i;
                };
          } else if (i == groups.length) {
            section = tab = 0;
            filters.reset(section);
            query = "";
            load(false);
          } else search();
        });
  }

  void search() {
    EditText input = new EditText(this);
    input.setSingleLine();
    input.setHint("Фильм или сериал");
    input.setInputType(InputType.TYPE_CLASS_TEXT);
    input.setText(query);
    input.selectAll();
    input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
    AlertDialog dlg =
        new AlertDialog.Builder(this)
            .setTitle("Поиск в 2SUB")
            .setView(input)
            .setPositiveButton(
                "Найти",
                (d, w) -> {
                  String q = input.getText().toString().trim();
                  if (q.isEmpty()) return;
                  query = q;
                  tab = section = chip = 0;
                  load(false);
                })
            .setNegativeButton("Отмена", null)
            .create();
    input.setOnEditorActionListener(
        (v, a, e) -> {
          if (a != EditorInfo.IME_ACTION_SEARCH && a != EditorInfo.IME_ACTION_DONE) return false;
          dlg.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
          return true;
        });
    dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    dlg.show();
    input.requestFocus();
  }

  void pair() {
    if (login) {
      list(
          "Профиль 2SUB",
          Arrays.asList("Вернуться", "Выйти на этом устройстве"),
          0,
          i -> {
            if (i == 1) {
              api.forget();
              prefs.edit().remove("session").apply();
              login = false;
              section = tab = 0;
              query = "";
              load(false);
            }
          });
      return;
    }
    panel = 2;
    qr = null;
    code = "";
    request(
        () -> api.json("v1/tv-login/start"),
        r -> {
          String id = r.getString("session_id"), link = r.getString("pairing_url");
          if (!link.startsWith(SITE + "/tv"))
            throw new java.io.IOException("Неверная ссылка для входа");
          BitMatrix matrix = new QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, 420, 420);
          qr = Bitmap.createBitmap(420, 420, Bitmap.Config.RGB_565);
          for (int y = 0; y < 420; y++)
            for (int x = 0; x < 420; x++)
              qr.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
          code = r.getString("code");
          poll(id, task, SystemClock.elapsedRealtime() + r.optInt("expires_in", 600) * 1000L);
        });
  }

  void poll(String id, int token, long end) {
    handler.postDelayed(
        () -> {
          if (token != task || panel != 2) return;
          if (SystemClock.elapsedRealtime() > end) {
            qr = null;
            message = "Код устарел. ОК — обновить";
            home.invalidate();
            return;
          }
          work.execute(
              () -> {
                try {
                  String status =
                      api.json("v1/tv-login/status?session_id=" + enc(id)).getString("status");
                  if (status.equals("approved"))
                    api.text(SITE + "/tv-login/finish?session_id=" + enc(id));
                  if ((status.equals("approved") || status.equals("ok")) && !api.verifySession()) {
                    handler.post(
                        () -> {
                          if (token == task) {
                            qr = null;
                            message = "Вход не подтверждён. ОК — повторить";
                            home.invalidate();
                          }
                        });
                    return;
                  }
                  handler.post(
                      () -> {
                        if (token != task || panel != 2) return;
                        if (status.equals("pending")) {
                          poll(id, token, end);
                          return;
                        }
                        if (status.equals("approved") || status.equals("ok")) {
                          try {
                            saveLogin();
                          } catch (Exception ignored) {
                          }
                          panel = -1;
                          qr = null;
                          login = true;
                          related.clear();
                          title = null;
                          detail = null;
                          tab = section = 0;
                          query = "";
                          load(false);
                          say("Вход в 2SUB выполнен");
                        } else {
                          message = "Код недействителен. ОК — обновить";
                          qr = null;
                          home.invalidate();
                        }
                      });
                } catch (Exception e) {
                  handler.post(
                      () -> {
                        if (token == task) poll(id, token, end);
                      });
                }
              });
        },
        3000);
  }

  int playId() {
    return title.series()
        ? prefs.getInt(
            "episode" + title.id, detail.episodes.isEmpty() ? 0 : detail.episodes.get(0).id)
        : title.id;
  }

  void play(int id) {
    if (id <= 0) {
      say("Нет опубликованных серий");
      return;
    }
    if (detail.pay) {
      info(
          "По подписке",
          "2SUB указывает, что этот материал доступен по подписке. Проверьте доступ в своём профиле"
              + " на 2sub.movie.");
      return;
    }
    request(
        () -> api.video(id),
        r -> {
          String name = title.name;
          for (Episode ep : detail.episodes)
            if (ep.id == id) name += "    ·    " + ep.season + " сезон   " + ep.num + " серия";
          player = new Player(this, id, name, r);
          scheduleRotation();
          home.setVisibility(View.GONE);
          root.addView(player);
          player.requestFocus();
        });
  }

  void nextEpisode(int played) {
    for (int i = 1; i < detail.episodes.size(); i++) {
      if (detail.episodes.get(i - 1).id == played) {
        int next = detail.episodes.get(i).id;
        closePlayer();
        play(next);
        return;
      }
    }
    if (player != null) player.show();
  }

  void playing(int id) {
    if (title.series()) prefs.edit().putInt("episode" + title.id, id).apply();
    history.remove(title.id);
    history.put(title.id, title);
    if (history.size() > 100) history.remove(history.keySet().iterator().next());
    store("history", history);
  }

  void closePlayer() {
    Player old = player;
    if (old == null) return;
    player = null;
    old.release();
    root.removeView(old);
    scheduleRotation();
    home.setVisibility(View.VISIBLE);
    home.requestFocus();
    home.invalidate();
  }

  void episodes() {
    TreeSet<Integer> set = new TreeSet<>();
    for (Episode ep : detail.episodes) set.add(ep.season);
    if (set.isEmpty()) {
      say("Нет доступных серий");
      return;
    }
    List<Integer> seasons = new ArrayList<>(set);
    if (seasons.size() == 1) {
      season(seasons.get(0));
      return;
    }
    List<String> labels = new ArrayList<>();
    int n = 0;
    for (int i : seasons) labels.add("Сезон " + i);
    for (Episode ep : detail.episodes) if (ep.id == playId()) n = seasons.indexOf(ep.season);
    list(
        "Сезоны",
        labels,
        n,
        i -> {
          season(seasons.get(i));
          previousPanel =
              () -> {
                episodes();
                option = i;
              };
        });
  }

  void season(int number) {
    List<String> labels = new ArrayList<>();
    List<Episode> eps = new ArrayList<>();
    int n = 0;
    for (Episode ep : detail.episodes)
      if (ep.season == number) {
        if (ep.id == playId()) n = eps.size();
        eps.add(ep);
        labels.add(
            ep.num
                + " серия    "
                + ep.name
                + (prefs.getInt("pos" + ep.id, 0) > 0 ? "   •   продолжить" : ""));
      }
    list("Сезон " + number, labels, n, i -> play(eps.get(i).id));
  }

  List<String> actions() {
    List<String> l = new ArrayList<>();
    l.add(
        detail.pay
            ? "По подписке"
            : prefs.getInt("pos" + playId(), 0) > 0 ? "Продолжить" : "Смотреть");
    if (title.series()) l.add("Серии");
    l.add("Закладка");
    l.add("Описание");
    if (!detail.study.isEmpty()) l.add("Язык");
    if (!detail.reviews.isEmpty()) l.add("Отзывы");
    if (!detail.similar.isEmpty()) l.add("Похожие");
    return l;
  }

  void act() {
    String s = actions().get(action);
    switch (s) {
      case "Серии":
        episodes();
        break;
      case "Закладка":
        favorite(title);
        break;
      case "Язык":
        studyRows.clear();
        for (Map.Entry<String, String> entry : detail.study.entrySet()) {
          List<String> lines = home.wrap(entry.getValue(), 468, 16);
          for (int i = 0; i < lines.size(); i += 2)
            studyRows.add(
                new String[] {
                  entry.getKey(), lines.get(i), i + 1 < lines.size() ? lines.get(i + 1) : ""
                });
        }
        panel = 4;
        scroll = 0;
        home.enter();
        break;
      case "Описание":
        info(title.name, english ? detail.english : detail.desc);
        break;
      case "Отзывы":
        info("Отзывы зрителей", detail.reviews);
        break;
      case "Похожие":
        showGrid(detail.similar);
        break;
      default:
        play(playId());
    }
  }

  void focusFilters() {
    band = 1;
    if (section != 4) chip = query.isEmpty() ? Filters.nearest(home.width, cols, index) : 0;
  }

  @Override
  public void onBackPressed() {
    if (player != null) {
      if (!player.back()) closePlayer();
      return;
    }
    if (panel >= 0) {
      if (panel == 0) preview = Collections.emptyList();
      if (panel == 2) {
        cancel();
        qr = null;
        message = "";
      }
      Runnable parent = panel == 0 ? previousPanel : null;
      panel = -1;
      previousPanel = null;
      if (parent != null) parent.run();
      if (panel < 0) {
        filmography = null;
        scheduleRotation();
      }
    } else if (title != null && loading && detail != null) {
      cancel();
    } else if (title != null) {
      cancel();
      title = null;
      detail = null;
      scheduleRotation();
      if (!related.isEmpty()) {
        related.pop().run();
        return;
      }
      if (section == 4) {
        int old = index;
        load(false);
        if (!items.isEmpty()) reveal(Math.min(old, items.size() - 1));
      }
    } else if (first > 0 && band == 2) focusFilters();
    else if (first == 0 && band < 2 && !items.isEmpty()) band = 2;
    else if (section != 0 || !query.isEmpty() || !filters.query().equals("order=site_popularity")) {
      section = tab = chip = 0;
      query = "";
      filters.reset(section);
      load(false);
    } else {
      finish();
      return;
    }
    home.invalidate();
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent e) {
    int key = e.getKeyCode();
    if (key == KEYCODE_BACK) return super.dispatchKeyEvent(e);
    boolean ok = key == KEYCODE_ENTER || key == KEYCODE_DPAD_CENTER || key == KEYCODE_NUMPAD_ENTER;
    if (!ok && (key < 19 || key > 22) && !(key >= 85 && key <= 90 || key == 126 || key == 127))
      return super.dispatchKeyEvent(e);
    if (e.getAction() != KeyEvent.ACTION_DOWN || ok && e.getRepeatCount() > 0) return true;
    if (player != null) {
      player.key(key, ok);
      return true;
    }
    boolean up = key == 19, down = key == 20, left = key == 21, right = key == 22;
    int dx = right ? 1 : left ? -1 : 0, dy = down ? 1 : up ? -1 : 0;
    if ((dx != 0 || dy != 0) && e.getRepeatCount() == 0 && (panel == 3 || panel < 0))
      home.animateFocus();
    if (panel == 3) {
      int pos = filmIndex + dx + cols * dy;
      if (ok) openRelated(filmography.get(filmIndex));
      else if (pos >= 0
          && (dx == 0 || pos / cols == filmIndex / cols)
          && pos / cols <= (filmography.size() - 1) / cols) {
        filmIndex = Math.min(pos, filmography.size() - 1);
        filmFirst = gridStart(filmIndex, filmFirst);
      }
    } else if (panel == 4) {
      scroll = Math.min(Math.max(0, studyRows.size() - 5), Math.max(0, scroll + dy));
      if (ok || left) onBackPressed();
    } else if (panel == 2) {
      if (ok && qr == null && !loading) pair();
    } else if (panel == 1) {
      scroll = Math.max(0, Math.min(Math.max(0, textLines.size() - 12), scroll + dy * 9));
      if (ok) onBackPressed();
    } else if (panel == 0) {
      if (editing >= 0 && right) {
        previousPanel = null;
        onBackPressed();
        if (!items.isEmpty()) band = 2;
      } else if (editing >= 0 && left) onBackPressed();
      else {
        option = Math.max(0, Math.min(options.size() - 1, option + dy));
        if (ok) {
          if (editing < 0) panel = -1;
          choose.accept(option);
        }
      }
    } else if (title != null) {
      if (detail != null && !loading) {
        if (inCast) {
          actor = Math.max(0, Math.min(detail.cast.size() - 1, actor + dx));
          if (up) inCast = false;
          else if (ok) actorFilms();
        } else {
          action = Math.max(0, Math.min(actions().size() - 1, action + dx));
          if (ok) act();
          else if (down && !detail.cast.isEmpty()) inCast = true;
          else if (down && title.series()) episodes();
          else if (up && !detail.english.isEmpty()) english = !english;
        }
      }
    } else if (band == 0) {
      tab = Math.max(0, Math.min(tabs.length - 1, tab + dx));
      if (down) band = 1;
      if (ok) {
        if (tab == 5) search();
        else if (tab == 6) pair();
        else {
          section = tab;
          query = "";
          chip = 0;
          filters.reset(section);
          load(false);
        }
      }
    } else if (band == 1) {
      chip =
          Math.max(
              0, Math.min(section == 4 ? 1 : query.isEmpty() ? groups.length - 1 : 0, chip + dx));
      if (up) {
        tab = query.isEmpty() ? section : 5;
        band = 0;
      } else if (down && !items.isEmpty()) band = 2;
      if (ok) {
        if (section == 4) load(false);
        else if (!query.isEmpty()) search();
        else filterList(chip);
      }
    } else if (items.isEmpty()) {
      if (up) {
        band = 0;
        tab = section;
      } else if (ok && !loading) load(false);
    } else if (left && index % cols == 0) {
      if (e.getRepeatCount() == 0) side();
    } else if (up && index < cols) {
      focusFilters();
    } else if (ok) open(items.get(index));
    else if (dx != 0) {
      if (index / cols == (index + dx) / cols) reveal(index + dx);
    } else if (dy != 0) {
      if (down && index + cols >= items.size() && more && !loading) load(true);
      else if (up || index / cols < (items.size() - 1) / cols)
        reveal(Math.min(index + cols * dy, items.size() - 1));
    }
    if (ok && panel < 0 && detail != null) scheduleRotation();
    home.invalidate();
    return true;
  }

  @Override
  public void onResume() {
    super.onResume();
    scheduleRotation();
  }

  @Override
  public void onPause() {
    handler.removeCallbacks(rotate);
    if (player != null) player.pause();
    super.onPause();
  }

  @Override
  public void onDestroy() {
    cancel();
    closePlayer();
    handler.removeCallbacksAndMessages(null);
    home.photos.shutdownNow();
    work.shutdownNow();
    super.onDestroy();
  }

  final class Home extends Screen {
    Home() {
      super(MainActivity.this, MainActivity.this.api);
    }

    @Override
    void layoutGrid(int w, int h) {
      width = Math.max(840, Math.min(1360, Math.round(540f * w / h)));
      cols = Math.round((width - 36) / 154f);
      first = gridStart(index, first);
      filmFirst = gridStart(filmIndex, filmFirst);
    }

    @Override
    void swipe(int key) {
      if ((key == 21 || key == 22)
          && touchY >= 401
          && panel < 0
          && detail != null
          && !detail.cast.isEmpty()) inCast = true;
      MainActivity.this.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
    }

    void select() {
      swipe(KEYCODE_DPAD_CENTER);
    }

    int badge(int x, int y, String source, String number, int color) {
      if (number.isEmpty() || number.equals("0") || number.equals("0.0")) return x;
      box(x, y, 84, 25, 7, 0xf21e293a);
      box(x + 3, y + 3, 40, 19, 4, color);
      center(source, x + 3, y + 17, 40, 12, INK);
      center(number, x + 43, y + 18, 40, 15, WHITE);
      return x + 92;
    }

    int ratings(Title t, int x, int y) {
      x = badge(x, y, "КП", t.kp, 0xffff995a);
      x = badge(x, y, "IMDb", t.imdb, 0xffffd45e);
      if (t.kp.isEmpty() || t.imdb.isEmpty()) x = badge(x, y, "TMDB", t.tmdb, 0xff75e4d9);
      return x;
    }

    void heading(Title t, int y) {
      int right = width - 24;
      int count = (t.kp.isEmpty() ? 0 : 1) + (t.imdb.isEmpty() ? 0 : 1);
      if (count < 2 && !t.tmdb.isEmpty()) count++;
      int end = right - count * 92;
      ratings(t, end + 8, y + 9);
      box(24, y + 9, 4, 25, 2, MINT);
      int space = end - 54;
      font(22, true, WHITE);
      int size = 22;
      while (size > 16 && paint.measureText(t.name) > space) font(--size, true, WHITE);
      int len = (int) paint.measureText(t.name);
      if (len > space) {
        paragraph(t.name, 38, y + 17, space, 16, 18, 2, WHITE);
      } else {
        label(t.name, 38, y + 29, space, size, WHITE, true);
        if (space - len > 95) label(t.meta, 56 + len, y + 28, space - len - 18, 15, DIM, false);
      }
    }

    void grid(List<Title> data, int start, int pos, int y, boolean person) {
      int step = (width - 36) / cols, w = step - 12, h = (508 - y) / 2;
      for (int i = 0; i < cols * 2 && i + start < data.size(); i++) {
        final int n = i + start;
        Title t = data.get(n);
        int id = prefs.getInt("episode" + t.id, t.id);
        float progress =
            prefs.getInt("pos" + id, 0) / (float) Math.max(1, prefs.getInt("dur" + id, 1));
        int x = 24 + (i % cols) * step, top = y + (i / cols) * (h + 12);
        poster(
            t,
            x,
            top,
            w,
            h,
            (person || band == 2 && panel < 0 && title == null) && pos == n,
            saved.containsKey(t.id),
            Math.min(1, progress));
        hit(
            x,
            top,
            w,
            h,
            () -> {
              if (person) filmIndex = n;
              else {
                band = 2;
                index = n;
              }
              select();
            });
      }
    }

    void menuIcon(int n, int x, boolean focus) {
      int cx = x + 21, cy = 27;
      int color = focus ? INK : section == n ? MINT : WHITE;
      c.save();
      if (focus) focusZoom(cx, cy, .10f);
      paint.setColor(focus ? MINT : SOFT);
      c.drawCircle(cx, cy, 19, paint);
      if (n == 4) {
        heart(cx - 11, cy - 11, 22, section == 4, color);
      } else if (n == 5) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f);
        c.drawCircle(cx - 2, cy - 2, 7, paint);
        c.drawLine(cx + 3, cy + 3, cx + 10, cy + 10, paint);
        paint.setStyle(Paint.Style.FILL);
      } else {
        paint.setColor(color);
        c.drawCircle(cx, cy - 5, 5, paint);
        c.drawArc(cx - 10, cy + 2, cx + 10, cy + 16, 180, 180, true, paint);
        if (login && !api.avatar.isEmpty()) {
          clip.reset();
          clip.addCircle(cx, cy, focus ? 15 : 18, Path.Direction.CW);
          c.clipPath(clip);
          picture(api.avatar, cx - 18, cy - 18, 36, 36);
        }
      }
      c.restore();
    }

    void catalog() {
      boolean top = first == 0 || band < 2;
      if (top) {
        label("2SUB", 24, 35, 90, 25, MINT, true);
        int x = 115;
        for (int i = 0; i < tabs.length; i++) {
          final int n = i;
          int w = i >= 4 ? 42 : new int[] {96, 90, 100, 110}[i];
          boolean focus = band == 0 && tab == i;
          if (i >= 4) {
            x = width - 66 - (6 - i) * 56;
            menuIcon(i, x, focus);
          } else {
            if (focus) box(x, 10, w, 34, 8, MINT);
            if (section == i && !focus) box(x + 14, 43, w - 28, 3, 2, MINT);
            center(tabs[i], x, 32, w, 16, focus ? INK : section == i ? WHITE : DIM);
          }
          hit(
              x,
              5,
              w,
              44,
              () -> {
                tab = n;
                band = 0;
                select();
              });
          x += w + Math.min(24, (width - 790) / 7);
        }
        x = 24;
        for (int i = 0; i < (section == 4 ? 2 : query.isEmpty() ? groups.length : 1); i++) {
          final int n = i;
          String name =
              section == 4
                  ? (i == 0 ? "Закладки" : "История")
                  : !query.isEmpty() ? "Поиск  ·  " + query : filters.name(i);
          int w =
              section == 4
                  ? 140
                  : !query.isEmpty()
                      ? 370
                      : Filters.chipWidth(i, width);
          pill(
              name,
              x,
              56,
              w,
              33,
              band == 1 && chip == i,
              section == 4 ? chip == i : query.isEmpty() && filters.selected[i] != 0);
          hit(
              x,
              52,
              w,
              40,
              () -> {
                chip = n;
                band = 1;
                select();
              });
          x += w + 9;
        }
      }
      if (!items.isEmpty()) {
        boolean active = band == 2 && panel < 0 && title == null;
        if (active) heading(items.get(index), top ? 92 : 9);
        grid(items, first, index, top ? (active ? 139 : 105) : 60, false);
      } else if (panel == 0 && loading && !preview.isEmpty()) {
        grid(preview, 0, -1, 105, false);
      } else {
        center(loading ? "Загружаем каталог…" : message, 24, 272, width - 48, 21, WHITE);
        if (!loading) center("↑  Разделы       ОК  Выбрать", 24, 317, width - 48, 16, DIM);
      }
    }

    void personGrid() {
      boolean similar = filmography == detail.similar;
      label("‹", 22, 51, 30, 36, MINT, true);
      hit(0, 0, 66, 79, MainActivity.this::onBackPressed);
      label(
          similar ? title.name : detail.cast.get(actor).name, 61, 51, width - 254, 30, WHITE, true);
      label(similar ? "ПОХОЖИЕ" : "ФИЛЬМОГРАФИЯ", width - 173, 47, 152, 14, MINT, true);
      heading(filmography.get(filmIndex), 71);
      grid(filmography, filmFirst, filmIndex, 121, true);
    }

    void backdrop() {
      int left = width / 6;
      int h = detail.cast.isEmpty() ? 540 : 410;
      String current = detail.frames.get(shot);
      picture(current, left, 0, width - left, h);
      if (nextShot != shot && panel < 0) {
        String next = detail.frames.get(nextShot);
        if (images.get(next) == null) picture(next, left, 0, width - left, h, 0);
        else {
          long now = SystemClock.uptimeMillis();
          if (transition == 0) transition = now;
          int alpha = (int) Math.min(255, (now - transition) * 255 / 520);
          picture(next, left, 0, width - left, h, alpha);
          if (alpha < 255) postInvalidateOnAnimation();
          else shot = nextShot;
        }
      }
      fade(left, 0, width - left, h, BG, 0x000a0e17, false);
      // Keep the last words legible even when a bright still replaces a dark one.
      int textEdge = 31 + Math.min(562, (int) (width * .62f));
      box(left, 0, textEdge - left, h, 0, 0x820a0e17);
      fade(textEdge, 0, (width - textEdge) * .62f, h, 0x820a0e17, 0x000a0e17, false);
      fade(0, h - 205, width, 205, 0x000a0e17, BG, true);
    }

    void cast() {
      int slots = Math.max(4, (width - 44) / 147);
      int step = (width - 50) / slots;
      actorFirst = Math.max(actor - slots + 1, Math.min(actor, actorFirst));
      label("В ролях", 30, 392, 126, 21, WHITE, true);
      for (int i = actorFirst; i < Math.min(actorFirst + slots, detail.cast.size()); i++) {
        Api.Person p = detail.cast.get(i);
        final int n = i;
        int x = 25 + (i - actorFirst) * step, mid = x + step / 2;
        boolean focus = inCast && i == actor;
        c.save();
        if (focus) focusZoom(mid, 458, .075f);
        if (focus) box(x + 4, 402, step - 8, 123, 12, 0xff15343a);
        clip.reset();
        clip.addCircle(mid, 441, 34, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        box(mid - 34, 407, 68, 68, 0, SOFT);
        center(p.name.substring(0, 1), mid - 34, 450, 68, 26, DIM);
        picture(p.photo, mid - 34, 407, 68, 68);
        c.restore();
        if (focus) {
          paint.setColor(MINT);
          paint.setStyle(Paint.Style.STROKE);
          paint.setStrokeWidth(3);
          c.drawCircle(mid, 441, 36, paint);
          paint.setStyle(Paint.Style.FILL);
        }
        center(p.name, x + 6, 495, step - 12, 14, focus ? MINT : WHITE);
        center(p.role, x + 6, 513, step - 12, 13, DIM);
        c.restore();
        hit(
            x,
            401,
            step,
            125,
            () -> {
              actor = n;
              inCast = true;
              select();
            });
      }
    }

    void film() {
      backdrop();
      int off = detail.cast.isEmpty() ? 48 : 0;
      c.save();
      c.translate(0, off + 24 * motion(entrance, 300));
      String kind =
          title.series() ? "СЕРИАЛ" : title.url.contains("/animation/") ? "АНИМАЦИЯ" : "ФИЛЬМ";
      label("2SUB", 30, 42, 78, 23, MINT, true);
      label(kind, 110, 40, 100, 14, DIM, true);
      if (title.series()) {
        int selected = playId();
        for (Episode ep : detail.episodes)
          if (ep.id == selected) {
            label(ep.season + " сезон   ·   " + ep.num + " серия", 195, 40, 232, 15, MINT, true);
            break;
          }
      }
      if (!detail.english.isEmpty()) {
        box(width - 128, 19, 100, 32, 16, 0xe10c1620);
        center(english ? "↑  EN  /  RU" : "↑  RU  /  EN", width - 128, 40, 100, 14, WHITE);
        hit(
            width - 138,
            off + 11,
            120,
            51,
            () -> {
              inCast = false;
              swipe(19);
            });
      }
      int tw = (int) (width * .62f);
      int size = 37;
      font(size, true, WHITE);
      while (size > 30 && paint.measureText(title.name) > tw) font(--size, true, WHITE);
      boolean longTitle = paint.measureText(title.name) > tw;
      int shift = longTitle ? 27 : 0;
      if (longTitle) paragraph(title.name, 29, 83, tw, 29, 32, 2, WHITE);
      else label(title.name, 29, 94, tw, size, WHITE, true);
      label(title.en, 31, 121 + shift, tw, 17, DIM, false);
      int x = ratings(title, 30, 139 + shift);
      if (!title.level.isEmpty()) {
        box(x, 139 + shift, 40, 25, 7, 0xff153f3d);
        center(title.level, x, 157 + shift, 40, 15, MINT);
        x += 50;
      }
      label(
          title.meta + (detail.length.isEmpty() ? "" : "   ·   " + detail.length),
          x,
          157 + shift,
          width - x - 26,
          16,
          WHITE,
          true);
      paragraph(
          english ? detail.english : detail.desc,
          31,
          198 + shift,
          Math.min(562, tw),
          18,
          24,
          longTitle ? 3 : 4,
          0xffe6ebf4);
      x = 30;
      List<String> buttons = actions();
      for (int i = 0; i < buttons.size(); i++) {
        String a = buttons.get(i);
        final int n = i;
        int w =
            i == 0
                ? 163
                : a.equals("Описание")
                    ? 113
                    : Math.min(
                        108, (width - 60 - 276 - 9 * (buttons.size() - 1)) / (buttons.size() - 2));
        boolean focus = !inCast && action == i;
        c.save();
        if (a.equals("Закладка")) w = 53;
        if (focus) focusZoom(x + w / 2f, 325, .065f);
        if (a.equals("Закладка")) {
          boolean savedHere = saved.containsKey(title.id);
          box(x, 302, w, 47, 10, focus ? MINT : SOFT);
          heart(x + 14, 313, 25, savedHere, focus ? INK : savedHere ? 0xffff829f : WHITE);
        } else pill(i == 0 && !detail.pay ? "▶   " + a : a, x, 302, w, 47, focus, i == 0);
        c.restore();
        hit(
            x,
            off + 298,
            w,
            55,
            () -> {
              inCast = false;
              action = n;
              select();
            });
        x += w + 9;
      }
      c.restore();
      if (!detail.cast.isEmpty()) cast();
    }

    void studyPanel() {
      c.translate(-72 * motion(entrance, 265), 0);
      hit(0, 0, width, 540, MainActivity.this::onBackPressed);
      int rows = Math.min(5, studyRows.size());
      int h = 94 + rows * 78;
      int top = (540 - h) / 2;
      box(26, top, 550, h, 20, 0xfa101924);
      label("Язык и речь", 52, top + 48, 310, 26, WHITE, true);
      if (!title.level.isEmpty()) {
        box(481, top + 19, 68, 37, 11, 0xff19443f);
        center(title.level, 481, top + 45, 68, 21, MINT);
      }
      for (int n = 0; n < rows; n++) {
        String[] row = studyRows.get(n + scroll);
        int y = top + 70 + 78 * n;
        int color = n == 0 ? MINT : n == 1 ? GOLD : n == 2 ? 0xffb6abff : 0xff90ceff;
        box(45, y, 511, 72, 11, 0xff1b2839);
        box(56, y + 14, 4, 43, 2, color);
        label(row[0], 72, y + 21, 464, 15, color, true);
        label(row[1], 72, y + 43, 468, 16, WHITE, false);
        label(row[2], 72, y + 62, 468, 16, WHITE, false);
      }
      if (studyRows.size() > rows)
        box(
            564,
            top + 70 + scroll * 390f / studyRows.size(),
            3,
            390f * rows / studyRows.size(),
            2,
            MINT);
    }

    void filterPanel() {
      c.translate(-105 * motion(entrance, 255), 0);
      box(0, 0, 440, 540, 0, PANEL);
      hit(440, 0, width - 440, 540, MainActivity.this::onBackPressed);
      label(panelTitle, 28, 47, 390, 25, WHITE, true);
      boolean multi = editing >= 0;
      int rows = 9;
      int mask = multi ? filters.selected[editing] : 0;
      int start = Math.max(0, Math.min(option - 4, options.size() - rows));
      for (int i = start; i < Math.min(options.size(), start + rows); i++) {
        int y = 66 + 46 * (i - start);
        boolean active = i == option;
        boolean checked = multi && (i == 0 ? mask == 0 : (mask & (1 << i)) != 0);
        if (active) box(20, y, 399, 40, 9, MINT);
        label(
            options.get(i),
            35,
            y + 26,
            340,
            17,
            active ? INK : checked ? MINT : WHITE,
            active || checked);
        if (checked) center("✓", 375, y + 27, 33, 20, active ? INK : MINT);
        final int n = i;
        hit(
            20,
            y,
            399,
            43,
            () -> {
              option = n;
              select();
            });
      }
      if (multi) {
        label(
            editing == 1 ? "Выберите границы диапазона" : "→   К результатам",
            26,
            512,
            376,
            15,
            DIM,
            false);
        if (loading) box(24, 527, 392, 3, 2, MINT);
      } else label("Назад   Закрыть", 30, 516, 280, 14, DIM, false);
    }

    @Override
    void render() {
      c.drawColor(BG);
      if (panel == 3) {
        c.translate(0, 32 * motion(entrance, 280));
        personGrid();
      } else if (panel == 4) backdrop();
      else if (title != null && detail != null) film();
      else catalog();
      if (panel >= 0 && panel != 3) {
        taps.clear();
        box(
            0,
            0,
            width,
            540,
            0,
            panel == 0 && editing >= 0 ? 0x4500050d : panel == 4 ? 0x7f00050d : 0xc500050d);
      }
      if (panel == 4) studyPanel();
      else if (panel == 0) filterPanel();
      else if (panel == 1) {
        c.translate((width - 960) / 2f, 0);
        hit(0, 0, width, 540, MainActivity.this::onBackPressed);
        box(70, 36, 820, 468, 20, PANEL);
        label(panelTitle, 106, 88, 742, 26, MINT, true);
        for (int i = 0; i < 12 && scroll + i < textLines.size(); i++)
          label(textLines.get(i + scroll), 106, 134 + i * 27, 746, 19, WHITE, false);
        label(
            (textLines.size() > 12 ? "↑ ↓   Листать      " : "") + "ОК или Назад   Закрыть",
            106,
            475,
            742,
            15,
            DIM,
            false);
      } else if (panel == 2) {
        c.translate((width - 960) / 2f, 0);
        hit(
            0,
            0,
            width,
            540,
            () -> {
              if (qr == null && !loading) select();
              else MainActivity.this.onBackPressed();
            });
        box(102, 95, 756, 350, 18, PANEL);
        label("Вход в 2SUB", 140, 162, 390, 30, WHITE, true);
        if (qr != null) {
          paint.setColor(WHITE);
          c.drawBitmap(qr, null, new Rect(549, 135, 819, 405), paint);
          paragraph(
              "Отсканируйте QR-код телефоном или откройте 2sub.movie/tv и введите код",
              140,
              216,
              371,
              19,
              26,
              4,
              DIM);
          label(code, 140, 347, 380, 46, MINT, true);
        } else label(loading ? "Получаем код…" : message, 140, 242, 680, 18, WHITE, false);
        label("Назад   Отмена", 140, 403, 380, 15, DIM, false);
      }
      if ((loading && title != null && panel < 0) || !toast.isEmpty()) {
        int left = (width - 664) / 2;
        box(left, 457, 664, 54, 12, 0xfa283549);
        center(toast.isEmpty() ? "Загрузка…" : toast, left + 9, 490, 646, 17, WHITE);
      }
    }
  }
}
