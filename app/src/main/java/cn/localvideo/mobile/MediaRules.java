package cn.localvideo.mobile;

import java.text.Collator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Java port of LocalVideo core/natural-sort.js and the filename rules in core/utils.js. */
final class MediaRules {
    private static final Pattern PART = Pattern.compile("[0-9]+|[^0-9]+");
    private static final Pattern VIDEO = Pattern.compile("(?i).*\\.(mp4|m4v|mov|mkv|avi|flv|wmv|webm|ts|m2ts|mpg|mpeg|3gp|ogv|rmvb|rm|asf|vob|f4v)$");
    private static final ThreadLocal<Collator> ORDER = new ThreadLocal<Collator>() {
        protected Collator initialValue() { Collator c = Collator.getInstance(Locale.CHINA); c.setStrength(Collator.PRIMARY); return c; }
    };
    static boolean video(String name, String mime) { return VIDEO.matcher(name).matches() || (mime != null && mime.startsWith("video/")); }
    static String title(String name) {
        String clean = name.replaceFirst("\\.[^.]+$", "").replaceAll("[._]+", " ").replaceAll("\\s*-\\s*", " · ").trim();
        return clean.isEmpty() ? name : clean;
    }
    static int compare(String a, String b) {
        Matcher am = PART.matcher(a), bm = PART.matcher(b); int padding = 0;
        while (true) {
            boolean hasA = am.find(), hasB = bm.find();
            if (!hasA || !hasB) return hasA ? 1 : hasB ? -1 : padding;
            String x = am.group(), y = bm.group(); int diff;
            if (x.charAt(0) <= '9' && x.charAt(0) >= '0' && y.charAt(0) <= '9' && y.charAt(0) >= '0') {
                String nx = x.replaceFirst("^0+(?!$)", ""), ny = y.replaceFirst("^0+(?!$)", "");
                diff = nx.length() - ny.length(); if (diff == 0) diff = nx.compareTo(ny);
                if (padding == 0) padding = x.length() - y.length();
            } else diff = ORDER.get().compare(x, y);
            if (diff != 0) return diff;
        }
    }
    static String time(int ms) {
        int s = Math.max(ms, 0) / 1000;
        return s >= 3600 ? String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60) : String.format(Locale.ROOT,"%d:%02d",s/60,s%60);
    }
}
