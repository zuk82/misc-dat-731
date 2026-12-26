package com.example.asu.llm;

import java.net.URLEncoder;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A local draft can only produce a package-scoped VIEW request after confirmation. */
public final class WhatsAppDraft {
    private static final Pattern COMMAND = Pattern.compile(
        "(?is)^(?:tolong\\s+)?(?:siapkan|buat(?:kan)?|tulis(?:kan)?|susun)\\s+" +
        "(?:(?:draf(?:t)?\\s+)?pesan|draf(?:t)?|whatsapp|wa)\\s+" +
        "(?:(?:whatsapp|wa)\\s+)?(?:untuk|ke|kepada|buat)\\s+(.+)$");
    private static final Pattern BODY = Pattern.compile(
        "(?i)\\s*[,;]?\\s*\\b(?:isinya|berisi|isi)\\b\\s*:?\\s*|\\s*[:,]\\s*(?=[\"“])");
    private static final Pattern CHANNEL = Pattern.compile(
        "(?i)\\s+(?:lewat|via|di|dari|pakai|melalui)\\s+(?:whatsapp|wa)$");
    private static final Pattern BARE_SEND = Pattern.compile(
        "(?i)^(?:tolong\\s+)?kirim(?:kan)?\\s+pesan\\s+(?:ke|kepada|untuk)\\s+([\\p{L}][\\p{L} .'-]{0,79})[.]?$");
    public final String recipient;
    public final String payload;
    public final boolean explicitApp;
    public enum Route { UNAVAILABLE, INVALID, MANUAL, LOOKUP, CHOOSE, CONFIRM }

    private WhatsAppDraft(String recipient, String payload, boolean explicitApp) {
        this.recipient = recipient;
        this.payload = payload;
        this.explicitApp = explicitApp;
    }

    public WhatsAppDraft edit(String body) {
        return new WhatsAppDraft(recipient, body, explicitApp);
    }

    private static final Pattern OTHER_REQUEST = Pattern.compile("(?i)\\b(?:dan|lalu|kemudian|sebelum|setelah|atau|bila|sambil|terus|jika|kalau|jangan|tanpa|kirim|lewat|via|melalui|pakai|dari|di|pesan|berisi|isi|isinya)\\b");
    private static boolean compound(String name) {
        return OTHER_REQUEST.matcher(name).find() || name.matches("(?s).*[,:;!?\\r\\n].*");
    }

    /** Incomplete send goals may offer preparation but never become a send grant. */
    public static WhatsAppDraft incompleteSend(String input) {
        Matcher m = BARE_SEND.matcher(input.trim());
        if (!m.matches()) return null;
        String name = m.group(1).trim().replaceFirst("[.]$", "");
        return compound(name) ? null : new WhatsAppDraft(name, "", false);
    }

    public static WhatsAppDraft parse(String input) {
        String raw = input.trim();
        Matcher m = COMMAND.matcher(raw);
        if (!m.matches()) return null;
        String tail = m.group(1);
        Matcher split = BODY.matcher(tail);
        boolean hasBody = split.find();
        String name = (hasBody ? tail.substring(0,split.start()) : tail).trim().replaceFirst("[.]$", "");
        boolean channel = CHANNEL.matcher(name).find() ||
            Pattern.compile("(?i)\\b(?:wa|whatsapp)\\b").matcher(raw.substring(0,m.start(1))).find();
        name = CHANNEL.matcher(name).replaceFirst("").trim();
        if (compound(name) || name.isEmpty()) return null;
        String body = hasBody ? tail.substring(split.end()) : "";
        if (body.length() >= 2 && ((body.startsWith("\"") && body.endsWith("\"")) ||
                (body.startsWith("“") && body.endsWith("”")))) {
            body = body.substring(1, body.length()-1);
        }
        return new WhatsAppDraft(name, body, channel);
    }

    public static String number(String raw) {
        return com.example.asu.identity.RecipientAddress.phone(raw);
    }

    public Route start(boolean available, boolean permission) {
        if (!available) return Route.UNAVAILABLE;
        if (payload.trim().isEmpty() || recipient.isEmpty()) return Route.INVALID;
        return destination(permission);
    }

    public Route destination(boolean permission) {
        if (number(recipient) != null) return Route.CONFIRM;
        if (!recipient.matches("[\\p{L}][\\p{L}\\p{M} .'-]{0,79}")) return Route.MANUAL;
        return permission ? Route.LOOKUP : Route.MANUAL;
    }

    public List<String> choices(List<String> raw) {
        List<String> result = new ArrayList<>();
        for (String candidate : raw) {
            String value = number(candidate);
            if (value != null && !result.contains(value)) result.add(value);
        }
        return result;
    }

    public Route resolve(List<String> choices) {
        if (choices.isEmpty()) return Route.MANUAL;
        return choices.size() == 1 ? Route.CONFIRM : Route.CHOOSE;
    }

    public interface Launcher {
        void launch(String action, String pkg, String url);
    }

    private boolean consumed;

    /** Called only from the positive button of the number-and-body review. */
    public synchronized boolean openReviewed(String pkg, String selected, Launcher launcher) {
        String explicit = number(recipient);
        if (explicit != null && !explicit.equals(number(selected))) return false;
        if (consumed || !("com.whatsapp".equals(pkg) || "com.whatsapp.w4b".equals(pkg))) return false;
        String url = reviewUrl(selected);
        consumed = true;
        launcher.launch("android.intent.action.VIEW", pkg, url);
        return true;
    }

    public String reviewUrl(String selected) {
        String digits = number(selected);
        if (digits == null || payload.trim().isEmpty()) throw new IllegalArgumentException();
        try {
            return "https://wa.me/" + digits + "?text=" +
                URLEncoder.encode(payload, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
