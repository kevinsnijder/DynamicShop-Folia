package org.minecraftsmp.dynamicshop.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Optional site theme: web/theme/theme.css and web/theme/theme.js are added to the website when
 * they exist. The folder belongs to the server owner; website updates never replace or remove it,
 * so a theme survives every plugin update.
 */
public final class WebTheme {
    public static final String FOLDER = "theme";
    private final Path web;

    public WebTheme(Path web) {
        this.web = web;
    }

    /**
     * Returns the index page with a stylesheet link before head ends and a script before body ends,
     * for each theme file that exists. Each link carries a hash of the file so caches and proxies
     * load a changed theme right away.
     */
    public String apply(String html) throws IOException {
        String css = revision("theme.css");
        String js = revision("theme.js");
        if (css != null)
            html = insertBefore(html, "</head>",
                    "<link rel=\"stylesheet\" href=\"" + FOLDER + "/theme.css?v=" + css + "\">\n");
        if (js != null)
            html = insertBefore(html, "</body>",
                    "<script src=\"" + FOLDER + "/theme.js?v=" + js + "\"></script>\n");
        return html;
    }

    /** First twelve hex characters of the file's SHA-256, or null when the file is missing. */
    private String revision(String name) throws IOException {
        Path file = web.resolve(FOLDER).resolve(name);
        if (!Files.isRegularFile(file)) return null;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
            return HexFormat.of().formatHex(hash).substring(0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Inserts text before the last occurrence of the marker, or appends it when the marker is missing. */
    private static String insertBefore(String html, String marker, String text) {
        int at = html.lastIndexOf(marker);
        if (at < 0) return html + text;
        return html.substring(0, at) + text + html.substring(at);
    }
}
