package local.twosub.cinema;

public class Check {
  public static void main(String[] args) throws Exception {
    java.util.List<Cue> lines =
        Cue.parse("WEBVTT\n\n1\n00:00:02.300 --> 00:01:03.050\n<b>Hello</b>\nПривет\n\n");
    assert lines.size() == 1 && lines.get(0).start == 2300 && lines.get(0).end == 63050;
    assert lines.get(0).orig.equals("Hello") && lines.get(0).ru.equals("Привет");
    for (int mode = 0; mode <= 3; mode++) {
      assert Cue.displayMode(mode, true) == mode;
      assert Cue.displayMode(mode, false) == (mode == 3 ? 3 : 0);
      assert Cue.displayMode(mode, true) == mode;
    }
    int[] nearest = {0, 1, 2, 2, 3, 4};
    for (int i = 0; i < nearest.length; i++) {
      assert Filters.nearest(960, 6, i) == nearest[i];
      assert Filters.nearest(960, 6, i + 54) == nearest[i];
    }
    assert Filters.nearest(840, 5, 0) == 0;
    assert Filters.nearest(1200, 8, 7) == 4;
    assert Api.score("0").isEmpty() && Api.score("0.0").isEmpty() && Api.score("6.2").equals("6.2");
    assert Api.profileImage(
            org.jsoup.Jsoup.parse(
                "<header><img class=profile-icon__picture src=/avatar.jpg></header>", Api.SITE))
        .equals(Api.SITE + "/avatar.jpg");
    assert Api.profileImage(org.jsoup.Jsoup.parse("<img src='/avatars/other.jpg'>", Api.SITE))
        .isEmpty();
    Filters f = new Filters();
    f.reset(1);
    f.selected[4] = Filters.toggle(4, f.selected[4], 2);
    f.selected[0] = Filters.toggle(0, Filters.toggle(0, 0, 3), 4);
    f.selected[2] = Filters.toggle(2, Filters.toggle(2, 0, 1), 2);
    f.selected[1] = Filters.toggle(1, Filters.toggle(1, 0, 4), 2);
    assert f.selected[1] == 28 && Filters.toggle(1, 28, 2) == 24;
    assert f.query()
        .equals(
            "order=site_popularity&type=movie.series&genres=comedy.crime&accent=us.en&complexity_from=A2&complexity_to=B2");
    String html = "<a data-film-list-card-id='42' href='/film/example/'>"
        + "<h3 class='card-content__title'>Пример</h3>"
        + "<span class='movie-hero-new__rating' title='Рейтинг IMDb'>7.4</span>"
        + "<span class='badge--level'>B1</span></a><a href='/invalid/'>Нет номера</a>";
    java.util.List<Api.Title> cards = Api.parseCards(org.jsoup.Jsoup.parse(html, Api.SITE), "a");
    assert cards.size() == 1;
    Api.Title example = Api.Title.load(cards.get(0).save());
    assert example.id == 42 && example.name.equals("Пример") && example.level.equals("B1");
    assert example.imdb.equals("7.4") && !example.locked();
    System.out.println("OK: captions, remote navigation, filters and catalog parsing");
    if (args.length == 0) return;
    if (args.length != 1 || !args[0].equals("--live"))
      throw new IllegalArgumentException("Usage: ./check.sh [--live]");
    Api a = new Api();
    assert !a.verifySession();
    Api.Page p = a.catalog("order=site_popularity", 1);
    System.out.println("Catalog " + p.total + " page " + p.titles.size());
    assert p.more && p.titles.size() >= 12;
    assert p.titles.stream()
        .anyMatch(t -> !t.imdb.isEmpty() || !t.kp.isEmpty() || !t.tmdb.isEmpty());
    for (Api.Title t : p.titles.subList(0, 10))
      System.out.println(t.id + " " + t.name + " " + t.meta + " " + t.level + " " + t.locked());
    for (String q : new String[] {"Пробираясь сквозь снег", "Гордость и предубеждение"}) {
      Api.Title t = a.search(q).titles.get(0);
      System.out.println(t.name + " " + t.url);
      Api.Detail d = a.detail(t);
      System.out.println(
          "desc "
              + d.desc.length()
              + " study "
              + d.study.size()
              + " similar "
              + d.similar.size()
              + " episodes "
              + d.episodes.size()
              + " image "
              + d.backdrop.length());
      assert d.study.containsKey("Лексика") && d.study.containsKey("Темп речи");
      assert !d.similar.isEmpty() && !d.similar.get(0).name.isEmpty();
      assert !d.desc.isEmpty() && !d.backdrop.isEmpty();
      if (t.series()) assert d.episodes.size() > 0;
      else {
        System.out.println("Frames " + d.frames.size() + " actors " + d.cast.size());
        assert d.frames.size() > 1 && !d.cast.isEmpty();
        Api.Person actor = d.cast.get(0);
        assert !actor.photo.isEmpty() && !actor.role.isEmpty();
        assert a.films(actor).stream().anyMatch(film -> film.id == t.id);
        assert Api.Title.load(t.save()).tmdb.equals(t.tmdb);
      }
    }
    Api.Page either = a.catalog("genres=comedy.crime&order=site_popularity", 1);
    assert either.total > a.catalog("genres=comedy&order=site_popularity", 1).total;
    assert either.total > a.catalog("genres=crime&order=site_popularity", 1).total;
    Api.Page multi = a.catalog(f.query(), 1);
    assert multi.total > 0 && multi.total < p.total;
    System.out.println("Combined " + multi.total);
    Api.Page filtered =
        a.catalog(
            "type=movie&genres=comedy&complexity_from=B1&complexity_to=B1&order=site_popularity",
            1);
    System.out.println("Filtered " + filtered.total + " " + filtered.titles.get(0).level);
    assert filtered.total > 0 && filtered.total < p.total;
  }
}
