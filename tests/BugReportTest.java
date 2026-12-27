package sts1solver.diag;

import sts1solver.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Exercise the archive writer without touching the real solver directory or opening Explorer. */
public final class BugReportTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static String text(ZipFile zip, String name) throws IOException {
        check(zip.getEntry(name) != null, "missing " + name);
        try (InputStream in = zip.getInputStream(zip.getEntry(name))) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0;) data.write(buf, 0, n);
            return new String(data.toByteArray(), UTF_8);
        }
    }

    public static void main(String[] args) throws Exception {
        String paths = "C:\\Users\\测试.User C:/USERS/测试.User c:\\\\Users\\\\测试.user 测试.User";
        check(BugReport.sanitize(paths, "C:\\Users\\测试.User")
                .equals("%USERPROFILE% %USERPROFILE% %USERPROFILE% %USER%"), "mixed path formats");
        check("导出日志".equals(BugReport.label()), "idle export button");
        Path root = Files.createTempDirectory("sts1-export-test-");
        String home = System.getProperty("user.home");
        Path blocked = Files.createFile(root.resolve("BlockedProfile"));
        Path settings = root.resolve("settings.txt");
        Path prefs = root.resolve("panel.properties");
        Path log = root.resolve("solver.log");
        File reports = root.resolve("reports").toFile();
        File first = null, second = null;
        try {
            // Simulate an unavailable live log. Errors should still be available for an export.
            System.setProperty("user.home", blocked.toString());
            for (int i = 0; i < 10; i++) Log.error("test-" + i, new IOException("错误 " + blocked));
            first = BugReport.writeBundle(reports, "hp=20", "第 1 回合");
            try (ZipFile zip = new ZipFile(first)) {
                check(zip.size() == 8 && zip.getEntry("README.txt") != null, "unexpected diagnostics files");
                String info = text(zip, "info.txt");
                check(info.contains("%USERPROFILE%") && !info.contains("mod version: ?"), "version / home masking");
                check(text(zip, "state.txt").contains("hp=20") && text(zip, "panel.txt").contains("第 1 回合"),
                        "live snapshot");
                check(text(zip, "solver.log").contains("missing"), "absent log");
                String errors = text(zip, "errors.log");
                check(!errors.contains("test-1") && errors.contains("test-2") && errors.contains("test-9"),
                        "recent error window");
                check(errors.contains("IOException: 错误 %USERPROFILE%") && errors.contains("BugReportTest.main")
                        && !errors.contains("BlockedProfile"), "redacted error stack");
            }
            byte[] large = new byte[(int) BugReport.LOG_TAIL_BYTES + 100];
            Arrays.fill(large, (byte) 'x');
            Files.write(log, large);
            Files.write(log, ("\n最新错误 " + blocked + "\n").getBytes(UTF_8), java.nio.file.StandardOpenOption.APPEND);
            Files.write(prefs, "autoSearch=true\n".getBytes(UTF_8));
            Files.write(settings, "deepSeconds=10\n".getBytes(UTF_8));
            Files.write(settings, large, java.nio.file.StandardOpenOption.APPEND);
            second = BugReport.writeBundle(reports, "第二次", "步骤");
            check(!first.equals(second) && first.isFile(), "existing report preserved");
            check(second.length() < BugReport.BUNDLE_LIMIT_BYTES, "attachment cap");
            try (ZipFile zip = new ZipFile(second)) {
                check(text(zip, "solver.log").equals("[earlier lines omitted]\n最新错误 %USERPROFILE%\n"),
                        "complete, redacted tail");
                check(text(zip, "settings.txt").equals("deepSeconds=10\n[truncated]\n"), "bounded settings");
                check(text(zip, "panel.properties").contains("autoSearch=true"), "panel settings");
            }
            try {
                BugReport.writeBundle(blocked.toFile(), "", "");
                throw new AssertionError("unwritable destination should fail");
            } catch (IOException expected) { }
            System.out.println("BugReportTest OK");
        } finally {
            System.setProperty("user.home", home);
            if (first != null) Files.deleteIfExists(first.toPath());
            if (second != null) Files.deleteIfExists(second.toPath());
            Files.deleteIfExists(reports.toPath());
            for (Path path : new Path[]{blocked, settings, prefs, log, root}) Files.deleteIfExists(path);
        }
    }
}
