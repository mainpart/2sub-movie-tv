package local.twosub.cinema;

import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;

final class Api {
  static final String SITE = "https://2sub.movie", ROOT = SITE + "/wp-json/yo/";
  final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
  private final String instance = UUID.randomUUID().toString().replace("-", "");
  private volatile String version = "", nonce = "";
  private volatile long checked;
  volatile String avatar = "";

  void forget() {
    cookies.getCookieStore().removeAll();
    nonce = "";
    avatar = "";
    checked = 0;
  }

  boolean verifySession() throws Exception {
    String html = text(SITE + "/catalog/");
    java.util.regex.Matcher m =
        java.util.regex.Pattern.compile("var auth = (\\{[^\\n]+?\\});").matcher(html);
    boolean signed =
        java.util.regex.Pattern.compile("window[.]yoWatchTime=\\{[^}]*\"userId\":([1-9][0-9]*)")
            .matcher(html)
            .find();
    nonce = signed && m.find() ? new JSONObject(m.group(1)).optString("nonce") : "";
    avatar = signed ? profileImage(Jsoup.parse(html, SITE + "/")) : "";
    checked = System.currentTimeMillis();
    return signed;
  }

  static String profileImage(Document doc) {
    String url =
        img(
            doc,
            "header img.profile-icon__picture, header img.header__user-img, header"
                + " img.auth-btn__avatar");
    return url.startsWith("https://") ? url : "";
  }

  static String enc(String x) throws Exception {
    return URLEncoder.encode(x, "UTF-8");
  }

  static boolean site(String s) {
    return s.startsWith(SITE + "/");
  }

  static void validate(URL u) throws IOException {
    if (!"https".equals(u.getProtocol()) || u.getUserInfo() != null || u.getHost().isEmpty())
      throw new IOException("Недоступный адрес");
  }

  byte[] read(String url, boolean post) throws Exception {
    URL u = new URL(url);
    for (int i = 0; i < 5; i++) {
      validate(u);
      boolean own = site(u.toString());
      HttpURLConnection c = (HttpURLConnection) u.openConnection();
      try {
        c.setConnectTimeout(10000);
        c.setReadTimeout(18000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"
                + " AndroidTV");
        c.setRequestProperty("Referer", SITE + "/catalog/");
        if (own) {
          for (Map.Entry<String, List<String>> h :
              cookies.get(u.toURI(), Collections.emptyMap()).entrySet())
            for (String v : h.getValue()) c.addRequestProperty(h.getKey(), v);
          if (u.getPath().startsWith("/wp-json/")) {
            c.setRequestProperty("X-Yo-Client-Instance", instance);
            if (!nonce.isEmpty()) c.setRequestProperty("X-WP-Nonce", nonce);
            if (!version.isEmpty()) c.setRequestProperty("X-Yo-Client-Version", version);
          }
        }
        if (post) {
          c.setRequestMethod("POST");
          c.setDoOutput(true);
          c.setFixedLengthStreamingMode(0);
          c.getOutputStream().close();
        }
        int status = c.getResponseCode();
        if (own) {
          cookies.put(u.toURI(), c.getHeaderFields());
          String v = c.getHeaderField("X-Yo-Server-Version");
          if (v != null) version = v;
        }
        if (status >= 300 && status < 400) {
          URL next = new URL(u, c.getHeaderField("Location"));
          if (own && !site(next.toString())) throw new IOException("Внешнее перенаправление");
          u = next;
          post = false;
          continue;
        }
        if (status == 401 || status == 403)
          throw new IOException("Проверьте вход и доступ к фильму в 2SUB");
        if (status != 200) throw new IOException("Ответ сервиса " + status);
        try (InputStream in = c.getInputStream()) {
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          byte[] buf = new byte[16384];
          int n;
          while ((n = in.read(buf)) != -1) {
            if (out.size() + n > 10000000) throw new IOException("Слишком большой ответ");
            out.write(buf, 0, n);
          }
          return out.toByteArray();
        }
      } finally {
        c.disconnect();
      }
    }
    throw new IOException("Ошибка перенаправления");
  }

  String text(String url) throws Exception {
    return new String(read(url, false), "UTF-8");
  }

  JSONObject json(String path) throws Exception {
    if (System.currentTimeMillis() - checked > 1800000)
      for (HttpCookie c : cookies.getCookieStore().getCookies())
        if (c.getName().startsWith("wordpress_logged_in")) {
          verifySession();
          break;
        }
    return new JSONObject(new String(read(ROOT + path, path.equals("v1/tv-login/start")), "UTF-8"));
  }

  static String value(Element e, String sel) {
    Element f = e.selectFirst(sel);
    return f == null ? "" : f.text();
  }

  static String img(Element e, String sel) {
    Element f = e.selectFirst(sel);
    return f == null ? "" : f.absUrl("src");
  }

  static String field(JSONObject j, String key) {
    return j.isNull(key) ? "" : j.optString(key);
  }

  static String score(String raw) {
    return raw.isEmpty() || raw.matches("0+([.,]0+)?") ? "" : raw;
  }

  static class Title {
    int id;
    String name = "",
        en = "",
        url = "",
        poster = "",
        meta = "",
        level = "",
        kp = "",
        imdb = "",
        tmdb = "",
        description = "";

    boolean series() {
      return url.contains("/series/");
    }

    boolean locked() {
      return !site(url) || url.contains("/login");
    }

    JSONObject save() throws Exception {
      return new JSONObject()
          .put("id", id)
          .put("name", name)
          .put("en", en)
          .put("url", url)
          .put("poster", poster)
          .put("meta", meta)
          .put("level", level)
          .put("kp", kp)
          .put("imdb", imdb)
          .put("tmdb", tmdb)
          .put("description", description);
    }

    static Title load(JSONObject j) {
      Title t = new Title();
      t.id = j.optInt("id");
      t.name = j.optString("name");
      t.en = j.optString("en");
      t.url = j.optString("url");
      t.poster = j.optString("poster");
      t.meta = j.optString("meta");
      t.level = j.optString("level");
      t.kp = score(j.optString("kp"));
      t.imdb = score(j.optString("imdb"));
      t.tmdb = score(j.optString("tmdb"));
      t.description = j.optString("description");
      return t;
    }
  }

  static void ratings(Element parent, Title t) {
    for (Element r : parent.select(".movie-hero-new__rating[title]")) {
      String score = score(r.text());
      if (score.isEmpty()) continue;
      switch (r.attr("title").toUpperCase(Locale.ROOT)) {
        case "РЕЙТИНГ КИНОПОИСК":
          t.kp = score;
          break;
        case "РЕЙТИНГ IMDB":
          t.imdb = score;
          break;
        case "РЕЙТИНГ TMDB":
          t.tmdb = score;
          break;
      }
    }
  }

  static List<Title> parseCards(Document doc, String selector) {
    List<Title> out = new ArrayList<>();
    for (Element a : doc.select(selector)) {
      Title t = new Title();
      String id = a.attr("data-film-list-card-id");
      Element b = a.selectFirst("[data-filmid]");
      if (id.isEmpty() && b != null) id = b.attr("data-filmid");
      if (!id.matches("[0-9]{1,9}")) continue;
      t.id = Integer.parseInt(id);
      t.url = a.absUrl("href");
      t.poster = img(a, "img.vertical-card__img");
      t.name = value(a, "h3.card-content__title");
      t.en = value(a, "h3.card-content__subtitle");
      t.meta = value(a, "h4.card-content__subtitle");
      t.level = value(a, ".badge--level");
      ratings(a, t);
      t.description = value(a, ".card-hover-description__text");
      if (!t.name.isEmpty()) out.add(t);
    }
    return out;
  }

  static class Page {
    List<Title> titles = new ArrayList<>();
    boolean more;
    int total;
  }

  Page catalog(String filter, int page) throws Exception {
    JSONObject data =
        json(
            "v1/filmlist?content_type=list&list_name=by_filter&filter_q="
                + enc(filter)
                + "&page="
                + page);
    Page result = new Page();
    result.total = data.optInt("total");
    result.titles =
        parseCards(Jsoup.parse(data.getString("data"), SITE + "/"), "a.js-film-list-card-link");
    result.more = "yes".equals(data.optString("rest")) && !result.titles.isEmpty();
    if (result.titles.isEmpty() && result.total > 0 && page == 1)
      throw new IOException("Формат каталога изменился");
    return result;
  }

  Page search(String q) throws Exception {
    Page result = new Page();
    JSONArray a = json("v1/search/suggest?q=" + enc(q)).getJSONArray("suggestions");
    for (int i = 0; i < a.length(); i++) {
      JSONObject j = a.getJSONObject(i);
      Title t = new Title();
      t.id = j.optInt("wp_id");
      String url = field(j, "url");
      t.url = url.startsWith("/") ? SITE + url : url;
      if (t.id < 1
          || !site(t.url)
          || !(t.url.contains("/film/") || t.series() || t.url.contains("/animation/"))) continue;
      t.name = field(j, "title_ru");
      t.en = field(j, "title_en");
      if (t.name.isEmpty()) t.name = t.en;
      t.poster = field(j, "poster_url");
      t.kp = score(field(j, "rating_kp"));
      t.imdb = score(field(j, "rating_imdb"));
      t.meta = field(j, "year");
      JSONArray genres = j.optJSONArray("genres");
      if (genres != null && genres.length() > 0) t.meta += ", " + genres.optString(0);
      result.titles.add(t);
    }
    result.total = result.titles.size();
    return result;
  }

  static class Episode {
    int id, season, num;
    String name;

    String label() {
      return season + " сезон   ·   " + num + " серия    " + name;
    }
  }

  static class Person {
    String name, role, photo, url;
  }

  List<Title> films(Person person) throws Exception {
    if (!person.url.startsWith(SITE + "/persons/"))
      throw new IOException("Недоступная фильмография");
    Document doc = Jsoup.parse(text(person.url), SITE + "/");
    List<Title> rows = parseCards(doc, "#cards-list a.js-film-list-card-link");
    if (rows.isEmpty()) throw new IOException("На 2SUB нет доступных фильмов этого актёра");
    return rows;
  }

  static class Detail {
    List<Person> cast = new ArrayList<>();
    List<String> frames = new ArrayList<>();
    String backdrop = "", desc = "", english = "", reviews = "";
    final Map<String, String> study = new LinkedHashMap<>();
    String length = "";
    boolean pay;
    List<Episode> episodes = new ArrayList<>();
    List<Title> similar = new ArrayList<>();
  }

  Detail detail(Title t) throws Exception {
    if (t.locked()) throw new IOException("Требуется вход");
    Document doc = Jsoup.parse(text(t.url), SITE + "/");
    if (doc.selectFirst("#play") == null)
      throw new IOException("Карточка недоступна. Проверьте вход в 2SUB");
    Detail d = new Detail();
    d.backdrop = img(doc, ".movie-hero-new__img-bg");
    Element original = doc.selectFirst(".movie-hero-new__title-img[alt]");
    if (t.en.isEmpty() && original != null && !t.name.equals(original.attr("alt")))
      t.en = original.attr("alt");
    Element ratings = doc.selectFirst(".movie-hero-new__ratings--side");
    if (ratings != null) ratings(ratings, t);
    for (Element script : doc.select("script:not([src])")) {
      String data = script.data();
      if (!data.contains("window.yoHeroBackdropFrames")) continue;
      int begin = data.indexOf('['), end = data.lastIndexOf(']');
      if (begin < 0 || end <= begin) continue;
      try {
        JSONArray shots = new JSONArray(data.substring(begin, end + 1));
        for (int i = 0; i < shots.length() && d.frames.size() < 6; i++) {
          String url = shots.getJSONObject(i).optString("d");
          if (site(url) && !d.frames.contains(url)) d.frames.add(url);
        }
      } catch (JSONException ignored) {
      } // The static cover still works without the optional gallery.
      break;
    }
    if (!d.backdrop.isEmpty() && !d.frames.contains(d.backdrop)) d.frames.add(0, d.backdrop);
    if (d.frames.isEmpty()) d.frames.add(t.poster);
    d.desc = value(doc, ".title-about__text");
    d.english = value(doc, ".title-about__alt p");
    if (d.desc.isEmpty()) d.desc = t.description;
    if (t.level.isEmpty()) t.level = value(doc, ".level-plate");
    for (Element row :
        doc.select(".hero .film-difficulty__row, .title-facts .film-difficulty__row")) {
      String name = value(row, ".film-difficulty__label"),
          hint = value(row, ".film-difficulty__hint");
      if (!hint.isEmpty()) d.study.putIfAbsent(name.isEmpty() ? "Особенности речи" : name, hint);
    }
    if (d.study.isEmpty())
      for (Element hint : doc.select(".title-facts .film-difficulty__hint"))
        d.study.put("Речь " + (d.study.size() + 1), hint.text());
    for (Element row : doc.select(".title-facts__row")) {
      String key = value(row, "dt");
      if (key.equals("Длительность")) d.length = value(row, "dd");
      if (key.equals("Субтитры") || key.equals("Акценты")) {
        String text = key.equals("Акценты") ? row.select("dd a.film-tag").text() : value(row, "dd");
        if (!text.isEmpty()) d.study.put(key, text.replaceAll(", *", ", "));
      }
    }
    for (Element actor : doc.select(".film-cast a.person-card[href]")) {
      Person person = new Person();
      person.url = actor.absUrl("href");
      person.name = value(actor, ".movie-about-slide__name");
      if (person.name.isEmpty()) person.name = value(actor, ".movie-about-slide__name-ru");
      person.role = value(actor, ".person-credit-badge__value");
      person.photo = img(actor, "img.movie-about-slide__img");
      if (!person.name.isEmpty() && person.url.startsWith(SITE + "/persons/")) d.cast.add(person);
    }
    for (Element e : doc.select(".film-reviews-strip .review-card--strip"))
      d.reviews += value(e, ".review-card__name") + "\n" + value(e, ".review-card__text") + "\n\n";
    d.similar = parseCards(doc, "#movie-similar-row a.vertical-card");
    d.pay = value(doc, "#play").toLowerCase(Locale.ROOT).contains("подписк");
    if (t.series()) {
      JSONArray es = json("v1/series-episodes/" + t.id).getJSONArray("episodes");
      for (int i = 0; i < es.length(); i++) {
        JSONObject e = es.getJSONObject(i);
        if (e.optInt("is_published") != 1 || e.optInt("is_future") == 1) continue;
        Episode x = new Episode();
        x.id = e.getInt("id");
        x.season = e.getInt("season_number");
        x.num = e.getInt("episode_number");
        x.name = field(e, "displayTitle");
        if (x.name.matches("[0-9]+ эпизод")) x.name = "";
        d.episodes.add(x);
      }
    }
    return d;
  }

  JSONObject video(int id) throws Exception {
    JSONObject r =
        json(
            "v2/videodata?id="
                + id
                + "&vtt=true&video=hls&domain=first&iphone=false&separateSubtitles=true&op=getinfo&delivery=0&qualityPreference=hd");
    if (!field(r, "video").startsWith("https://"))
      throw new IOException("Видео недоступно. Проверьте авторизацию и подписку в 2SUB");
    return r;
  }
}
