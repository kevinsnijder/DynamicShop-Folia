package org.minecraftsmp.dynamicshop.web;

import static org.junit.Assert.*;

import org.junit.*;
import org.junit.rules.TemporaryFolder;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public class WebThemeTest {
    private static final String PAGE =
            "<html><head><link rel=\"stylesheet\" href=\"style.css\"></head><body><script"
                    + " src=\"app.js\"></script></body></html>";

    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void leavesThePageAloneWithoutTheme() throws Exception {
        Path web = temp.newFolder("web").toPath();
        assertEquals(PAGE, new WebTheme(web).apply(PAGE));
    }

    @Test
    public void addsThemeFilesAfterTheBundledOnesWithContentRevisions() throws Exception {
        Path web = temp.newFolder("web").toPath(), theme = web.resolve(WebTheme.FOLDER);
        Files.createDirectories(theme);
        Files.writeString(theme.resolve("theme.css"), "body{color:red}");
        Files.writeString(theme.resolve("theme.js"), "document.title='x'");
        String html = new WebTheme(web).apply(PAGE);
        assertTrue(html.matches(
                "(?s).*style\\.css\"><link rel=\"stylesheet\" href=\"theme/theme\\.css\\?v=[0-9a-f]{12}\">\\s*</head>.*"));
        assertTrue(html.matches(
                "(?s).*app\\.js\"></script><script src=\"theme/theme\\.js\\?v=[0-9a-f]{12}\"></script>\\s*</body>.*"));
        String before = html;
        Files.writeString(theme.resolve("theme.css"), "body{color:blue}");
        assertNotEquals(before, new WebTheme(web).apply(PAGE));
    }

    @Test
    public void websiteUpdatesKeepTheTheme() throws Exception {
        Path data = temp.getRoot().toPath(), theme = data.resolve("web").resolve(WebTheme.FOLDER);
        Files.createDirectories(theme);
        Files.writeString(theme.resolve("theme.css"), "own theme");
        var manager =
                new WebFileManager(
                        data,
                        name ->
                                new ByteArrayInputStream(
                                        ("// DS-WEB-VERSION: 3.0\nnew " + name)
                                                .getBytes(StandardCharsets.UTF_8)));
        manager.update();
        assertEquals("own theme", Files.readString(theme.resolve("theme.css")));
    }
}
