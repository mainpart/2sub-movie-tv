package local.twosub.cinema;

import java.util.*;

final class Filters {
  static final String[] groups = {"Жанр", "Уровень", "Язык и акцент", "Сортировка", "Тип видео"};
  static final String[][] choices = {
    {
      "Все жанры",
      "Боевик",
      "Приключения",
      "Комедия",
      "Криминал",
      "Документальный",
      "Драма",
      "Семейный",
      "Фэнтези",
      "Исторический",
      "Ужасы",
      "Музыка",
      "Детектив",
      "Мелодрама",
      "Фантастика",
      "Триллер",
      "Военный",
      "Детский"
    },
    {"Любой уровень", "A1", "A2", "B1", "B2", "C1", "C2"},
    {
      "Все языки",
      "Английский · США",
      "Английский · Британия",
      "Английский · Австралия",
      "Английский · Ирландия",
      "Французский",
      "Немецкий",
      "Испанский",
      "Итальянский",
      "Корейский",
      "Японский"
    },
    {
      "Популярные",
      "Недавно добавлены",
      "Обновления",
      "Рейтинг Кинопоиска",
      "Рейтинг IMDb",
      "Сначала новые",
      "Сначала старые",
      "От простого",
      "От сложного"
    },
    {"Все типы", "Фильмы", "Сериалы", "Анимация"}
  };
  static final String[][] values = {
    {
      "",
      "action",
      "adventure",
      "comedy",
      "crime",
      "documentary",
      "drama",
      "family",
      "fantasy",
      "history",
      "horror",
      "music",
      "mystery",
      "romance",
      "science_fiction",
      "thriller",
      "war",
      "kids"
    },
    choices[1],
    {"", "us", "en", "au", "ie", "fr", "de", "es", "it", "ko", "ja"},
    {
      "site_popularity",
      "add_date",
      "updated",
      "rating_kp",
      "rating_imdb",
      "year",
      "year_increase",
      "difficulty_increase",
      "difficulty"
    },
    {"", "movie", "series", "animation"}
  };

  private static final int[] widths = {157, 151, 216, 195, 156};

  static int chipWidth(int group, int width) {
    return widths[group] * Math.min(960, width) / 960;
  }

  static int nearest(int width, int cols, int index) {
    int step = (width - 36) / cols;
    int center = (index % cols) * step + (step - 12) / 2;
    int best = 0, distance = Integer.MAX_VALUE, x = 0;
    for (int i = 0; i < widths.length; i++) {
      int w = chipWidth(i, width);
      int d = Math.abs(center - (x + w / 2));
      if (d < distance) {
        best = i;
        distance = d;
      }
      x += w + 9;
    }
    return best;
  }

  final int[] selected = new int[groups.length];

  void reset(int section) {
    Arrays.fill(selected, 0);
    if (section > 0 && section < 4) selected[4] = 1 << section;
  }

  static int toggle(int group, int mask, int n) {
    if (n == 0) return 0;
    int bit = 1 << n;
    if (group != 1 || mask == 0) return mask ^ bit;
    // 2SUB accepts one continuous CEFR interval.
    int lo = Integer.lowestOneBit(mask), hi = Integer.highestOneBit(mask);
    if (bit == lo || bit == hi) return mask ^ bit;
    if (bit > lo && bit < hi) return bit;
    return (Math.max(hi, bit) << 1) - Math.min(lo, bit);
  }

  static int first(int mask) {
    return mask == 0 ? 0 : Integer.numberOfTrailingZeros(mask);
  }

  static int last(int mask) {
    return 31 - Integer.numberOfLeadingZeros(mask);
  }

  static String labelFor(int group, int mask) {
    if (group == 3 || mask == 0) return choices[group][mask];
    String a = choices[group][first(mask)];
    if (Integer.bitCount(mask) == 1) return a;
    if (group == 1) return a + " – " + choices[1][last(mask)];
    String pair = a + ", " + choices[group][last(mask)];
    if (Integer.bitCount(mask) == 2 && pair.length() <= 17) return pair;
    return a + "  +" + (Integer.bitCount(mask) - 1);
  }

  String name(int group) {
    return labelFor(group, selected[group]);
  }

  String query() {
    String q = "order=" + values[3][selected[3]];
    for (int g : new int[] {4, 0, 2}) {
      if (selected[g] == 0) continue;
      StringJoiner joined = new StringJoiner(".");
      for (int n = 1; n < values[g].length; n++)
        if ((selected[g] & (1 << n)) != 0) joined.add(values[g][n]);
      q += "&" + (g == 4 ? "type" : g == 0 ? "genres" : "accent") + "=" + joined;
    }
    int range = selected[1];
    if (range != 0)
      q +=
          "&complexity_from="
              + choices[1][first(range)]
              + "&complexity_to="
              + choices[1][last(range)];
    return q;
  }
}
