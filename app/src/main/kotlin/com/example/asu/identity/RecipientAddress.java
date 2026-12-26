package com.example.asu.identity;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure address comparison. Neither names nor suffixes are identities. */
public final class RecipientAddress {
    private RecipientAddress() {}
    private static final Pattern HANDLE = Pattern.compile(
        "[\\w.+-]+@[\\w.-]+\\.[\\p{L}]{2,}|@[\\p{L}\\p{N}_.-]+");
    private static final Pattern TOKEN = Pattern.compile(
        HANDLE.pattern() + "|\\+?\\s*\\(?[0-9](?:[0-9() .-]*[0-9)])?");
    private static final Pattern MASK = Pattern.compile("(?i)\\[(?:PHONE|NUMBER|EMAIL|SECRET|NUM|OTP|ID_OR_CARD)\\]");
    private static final Pattern FORMAT = Pattern.compile("[\\p{Cf}]");
    private static final Pattern SPACE = Pattern.compile("[\\p{Z}\\s\\u0085]+");
    private static final Pattern DASH = Pattern.compile("[\\p{Pd}\\u2212]");

    private static String clean(String value) {
        String s = Normalizer.normalize(value, Normalizer.Form.NFC);
        s = SPACE.matcher(FORMAT.matcher(s).replaceAll("")).replaceAll(" ").trim();
        s = DASH.matcher(s).replaceAll("-").replace('＋','+').replace('（','(').replace('）',')');
        StringBuilder out = new StringBuilder();
        for (int i=0; i<s.length(); i++) {
            char c = s.charAt(i);
            int digit = Character.digit(c, 10);
            out.append(digit < 0 ? c : (char)('0'+digit));
        }
        return out.toString();
    }

    /** International digits, or the existing Indonesian mobile convention. */
    public static String phone(String raw) {
        if (raw == null || raw.length() > 128) return null;
        String s = clean(raw);
        if (!s.matches("\\+? *[0-9(][0-9() .-]*[0-9)]") ||
                !s.replaceAll("\\([0-9]+\\)", "0").replaceAll(" *([.-]) *", "$1").matches("\\+? *[0-9]+(?:[ .-][0-9]+)*"))
            return null;
        String digits = s.replaceAll("[() .-]", "");
        if (digits.startsWith("08")) digits = "62" + digits.substring(1);
        if (digits.startsWith("+")) digits = digits.substring(1);
        if (digits.startsWith("620") || !digits.matches("[1-9][0-9]{7,14}")) return null;
        if (digits.startsWith("628") && !digits.matches("628[0-9]{8,11}")) return null;
        return digits;
    }

    public static String key(String raw) {
        String s = raw.trim();
        if (HANDLE.matcher(s).matches()) return s;
        String digits = phone(s);
        return digits == null ? null : "+" + digits;
    }

    /** Inspect every candidate, including those in accessibility labels. */
    public static final class Evidence {
        private final Set<String> addresses = new LinkedHashSet<>();
        private boolean ambiguous;

        public void read(String label) {
            String value = clean(label);
            Matcher matcher = TOKEN.matcher(value);
            int end = 0;
            while (matcher.find()) {
                String gap = value.substring(end, matcher.start());
                if (gap.contains("+") || gap.contains("@")) ambiguous = true;
                end = matcher.end();
                String token = matcher.group().trim();
                String key = key(token);
                if (key != null) {
                    addresses.add(key);
                } else if (token.startsWith("+") || token.replaceAll("[^0-9]", "").length() >= 5) {
                    ambiguous = true;
                }
            }
            String rest = value.substring(end);
            if (rest.contains("+") || rest.contains("@") || value.contains("…")
                    || value.contains("...") || MASK.matcher(value).find())
                ambiguous = true;
        }
        public boolean mentions(String expected) {
            return addresses.contains(expected);
        }
        public boolean conflicts(String expected) {
            return ambiguous || addresses.size() > 1 ||
                (!addresses.isEmpty() && !addresses.contains(expected));
        }
        public boolean proves(String expected) {
            return expected != null && addresses.contains(expected) && !conflicts(expected);
        }
    }
}
