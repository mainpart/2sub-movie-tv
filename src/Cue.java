package local.twosub.cinema;

import java.util.*;
import java.util.regex.*;
import org.jsoup.Jsoup;

final class Cue {
  int start, end;
  String orig, ru;

  // Pausing changes only what is drawn, never the saved playback preference.
  static int displayMode(int selected, boolean playing) {
    return !playing && (selected == 1 || selected == 2) ? 0 : selected;
  }

  static int millis(String s) {
    String[] parts = s.replace(',', '.').split("[:.]");
    int n = 0;
    for (int i = 0; i < parts.length - 1; i++) n = n * 60 + Integer.parseInt(parts[i]);
    return n * 1000 + Integer.parseInt(parts[parts.length - 1]);
  }

  static List<Cue> parse(String text) {
    List<Cue> result = new ArrayList<>();
    Pattern stamp =
        Pattern.compile(
            "([0-9:]+[.,][0-9]{3}) +--> +([0-9:]+[.,][0-9]{3}).*?\n(.+)", Pattern.DOTALL);
    for (String block : text.replace("\r", "").split("\n\n+")) {
      Matcher m = stamp.matcher(block);
      if (!m.find()) continue;
      Cue cue = new Cue();
      cue.start = millis(m.group(1));
      cue.end = millis(m.group(2));
      org.jsoup.nodes.Element body = Jsoup.parseBodyFragment(m.group(3)).body();
      cue.orig = body.select("b").text();
      body.select("b").remove();
      cue.ru = body.text();
      if (cue.orig.isEmpty()) {
        cue.orig = cue.ru;
        cue.ru = "";
      }
      result.add(cue);
    }
    return result;
  }
}
