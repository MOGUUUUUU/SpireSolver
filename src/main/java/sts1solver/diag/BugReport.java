package sts1solver.diag;

import sts1solver.Gameplay;
import sts1solver.search.Solver;
import sts1solver.ui.RouteMetrics;
import sts1solver.ui.RouteRow;
import sts1solver.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Local diagnostics. Capture the live route on the game thread before a search can swap in a
 * simulated world. Only immutable strings cross to the thread doing file I/O and compression.
 */
public final class BugReport {

    /** How much of solver.log is packed. */
    public static final long LOG_TAIL_BYTES = 2L * 1024L * 1024L;

    /** Hard ceiling on the whole bundle; a bigger log means something is wrong with the log. */
    public static final long BUNDLE_LIMIT_BYTES = 8L * 1024L * 1024L;
    private static final int SETTINGS_BYTES = 64 * 1024;
    private static final int SNAPSHOT_CHARS = 64 * 1024;

    private static final Object LOCK = new Object();
    private static volatile boolean running;
    private static volatile String label = "导出日志";
    private static volatile long labelUntil;

    private BugReport() {
    }

    /** Text for the header button: idle name, progress, or the last result for a few seconds. */
    public static String label() {
        if (running) {
            return "导出中…";
        }
        if (System.currentTimeMillis() < labelUntil) {
            return label;
        }
        return "导出日志";
    }

    /**
     * Writes the bundle off the calling thread and then shows it in Explorer.
     *
     * <p>A second click while a bundle is being written is ignored, not queued: two zips from the
     * same moment carry the same information.
     */
    public static void export() {
        synchronized (LOCK) {
            if (running) {
                return;
            }
            running = true;
        }
        try {
            final String state = state();
            final String panel = panelText();
            Thread t = new Thread(() -> {
                try {
                    File zip = writeBundle(new File(Log.dir(), "reports"), state, panel);
                    label = "已导出";
                    Log.info("bug report written: reports/" + zip.getName() + " (" + zip.length() + " bytes)");
                    reveal(zip);
                } catch (Throwable e) {
                    label = "导出失败";
                    Log.error("bug report failed", e);
                } finally {
                    labelUntil = System.currentTimeMillis() + 6000L;
                    running = false;
                }
            }, "sts1-bug-report");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        } catch (Throwable e) {
            label = "导出失败";
            labelUntil = System.currentTimeMillis() + 6000L;
            running = false;
            Log.error("could not start bug report", e);
        }
    }

    /** Synchronous entry point for the native probe. */
    public static File writeBundle(File dir) throws IOException {
        return writeBundle(dir, state(), panelText());
    }

    static File writeBundle(File dir, String state, String panel) throws IOException {
        Path reports = Files.createDirectories(dir.toPath());
        File solver = dir.getParentFile();
        String home = System.getProperty("user.home", "");
        Path tmp = Files.createTempFile(reports, "report-", ".tmp");
        try {
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(tmp), StandardCharsets.UTF_8)) {
                putText(out, "README.txt", readme(), home);
                putText(out, "info.txt", info(), home);
                putText(out, "state.txt", bounded(state), home);
                putText(out, "panel.txt", bounded(panel), home);
                putText(out, "errors.log", Log.recentErrors(), home);
                for (String name : new String[]{"settings.txt", "panel.properties", "solver.log"}) {
                    putText(out, name, fileText(new File(solver, name), "solver.log".equals(name)), home);
                }
            }
            if (Files.size(tmp) > BUNDLE_LIMIT_BYTES) {
                throw new IOException("bundle too large");
            }
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
            for (int i = 0; ; ++i) {
                Path zip = reports.resolve("report-" + stamp + (i == 0 ? "" : "-" + i) + ".zip");
                try {
                    return Files.move(tmp, zip).toFile();
                } catch (FileAlreadyExistsException collision) {
                    // Two reports in the same millisecond must never replace each other.
                }
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static String readme() {
        return "尖塔求解 · SpireSolver 诊断日志\n\n"
                + "日志仅保存在本机。分享前请先检查内容，附上出错前的操作、预期结果和实际表现。\n\n"
                + "info.txt          求解器版本、Java、系统与内存\n"
                + "state.txt         导出时的战斗状态\n"
                + "panel.txt         搜索进度、路线和当前步骤\n"
                + "settings.txt      求解器设置\n"
                + "panel.properties  面板设置\n"
                + "solver.log        当前求解器日志的末尾，最多读取 2 MiB\n"
                + "errors.log        本次启动后最近 8 条错误，每条最多 8192 个字符\n\n"
                + "用户目录已替换为 %USERPROFILE%。压缩包不包含存档文件。\n";
    }

    private static String info() {
        StringBuilder b = new StringBuilder();
        b.append("generated: ").append(new Date()).append('\n');
        b.append("mod version: ").append(modVersion()).append('\n');
        b.append("java: ").append(System.getProperty("java.version", "?")).append(" (")
                .append(System.getProperty("java.vendor", "?")).append(")\n");
        b.append("os: ").append(System.getProperty("os.name", "?")).append(' ')
                .append(System.getProperty("os.version", "?")).append(" / ")
                .append(System.getProperty("os.arch", "?")).append('\n');
        b.append("locale: ").append(System.getProperty("user.language", "?")).append('_')
                .append(System.getProperty("user.country", "?")).append('\n');
        Runtime rt = Runtime.getRuntime();
        b.append("heap: ").append(rt.totalMemory() / (1024L * 1024L)).append(" MB of ")
                .append(rt.maxMemory() / (1024L * 1024L)).append(" MB max\n");
        b.append("solver dir: ").append(Log.dir()).append('\n');
        b.append("debug surface: ").append(sts1solver.SolverMod.debugSurface() ? "ON" : "off")
                .append('\n');
        return b.toString();
    }

    private static String modVersion() {
        // NOT "/ModTheSpire.json": every mod ships one at its jar root, so the classloader can hand
        // back a different mod's manifest (the first 1.0.0 bundle reported another mod's 5.56.0).
        // The build writes this file from the mod's own ModTheSpire.json, so there is one source.
        try (InputStream in = BugReport.class.getResourceAsStream("/sts1-engine-solver.version")) {
            if (in == null) {
                return "?";
            }
            byte[] version = new byte[256];
            int n = in.read(version);
            return n <= 0 ? "?" : new String(version, 0, n, StandardCharsets.UTF_8).trim();
        } catch (Throwable t) {
            return "?";
        }
    }

    /** The live fight, reduced to what a reader needs to reproduce it. */
    private static String state() {
        StringBuilder b = new StringBuilder();
        try {
            com.megacrit.cardcrawl.map.MapRoomNode node =
                    com.megacrit.cardcrawl.dungeons.AbstractDungeon.getCurrMapNode();
            b.append("act: ").append(com.megacrit.cardcrawl.dungeons.AbstractDungeon.id)
                    .append(" #").append(com.megacrit.cardcrawl.dungeons.AbstractDungeon.actNum);
            b.append(" floor: ").append(com.megacrit.cardcrawl.dungeons.AbstractDungeon.floorNum);
            b.append(" ascension: ").append(com.megacrit.cardcrawl.dungeons.AbstractDungeon.ascensionLevel);
            b.append(" room: ").append(node == null || node.room == null ? "?" : node.room.getClass().getSimpleName());
            b.append('\n');
            if (node != null && node.room != null && node.room.monsters != null) {
                for (com.megacrit.cardcrawl.monsters.AbstractMonster m : node.room.monsters.monsters) {
                    if (m == null) continue;
                    b.append("monster: ").append(m.id).append(" hp ").append(m.currentHealth)
                            .append(" block ").append(m.currentBlock).append(" intent ").append(m.intent).append('\n');
                }
            }
        } catch (Throwable t) {
            b.append("act: unavailable (").append(t).append(")\n");
        }
        try {
            com.megacrit.cardcrawl.characters.AbstractPlayer p =
                    com.megacrit.cardcrawl.dungeons.AbstractDungeon.player;
            if (p != null) {
                b.append("player: ").append(p.chosenClass).append(" hp ").append(p.currentHealth)
                        .append('/').append(p.maxHealth).append(" block ").append(p.currentBlock)
                        .append(" energy ").append(com.megacrit.cardcrawl.ui.panels.EnergyPanel.totalCount)
                        .append(" potions ");
                for (int i = 0; i < p.potions.size(); i++) {
                    b.append(p.potions.get(i) == null ? "-" : p.potions.get(i).name).append(' ');
                }
                b.append('\n');
            }
        } catch (Throwable t) {
            b.append("player: unavailable (").append(t).append(")\n");
        }
        try {
            b.append("phase: ").append("mode=")
                    .append(com.megacrit.cardcrawl.core.Settings.isDebug ? "debug" : "play")
                    .append(" screen=").append(com.megacrit.cardcrawl.dungeons.AbstractDungeon.screen)
                    .append('\n');
            b.append("turn: ").append(com.megacrit.cardcrawl.actions.GameActionManager.turn)
                    .append(" hasPlan: ").append(sts1solver.Gameplay.hasPlan())
                    .append(" planStale: ").append(sts1solver.Gameplay.planIsStale())
                    .append('\n');
        } catch (Throwable t) {
            b.append("phase: unavailable (").append(t).append(")\n");
        }
        return b.toString();
    }

    // Gameplay.lines() rebuilds / clears the route and updates the HUD. Read the published rows
    // directly so exporting a report cannot change what is shown or what will execute.
    private static String panelText() {
        StringBuilder b = new StringBuilder();
        try {
            b.append("status=").append(Gameplay.battleStatus()).append(" searching=").append(Gameplay.searching())
                    .append(" executing=").append(Gameplay.executing()).append(" stepIndex=").append(Gameplay.currentStep())
                    .append(" autoSearch=").append(Gameplay.autoSearch()).append(" autoExecute=").append(Gameplay.autoExecute())
                    .append('\n');
            if (Gameplay.searching()) {
                b.append("progress=").append(Gameplay.searchProgress()).append(" ms=").append(Gameplay.searchElapsed())
                        .append(" rate=").append(Gameplay.searchSpeed()).append(" preview=").append(Gameplay.previewBudget()).append('\n');
            }
            Solver.Result plan = Gameplay.currentPlan();
            if (plan != null) {
                b.append("plan=").append(plan.summary()).append(" verified=").append(plan.planVerified).append('\n');
                if (plan.searchWork >= 0)
                    b.append("rate=").append(RouteMetrics.speed(plan.searchWork,plan.searchMillis)).append('\n');
            }
            for (RouteRow row : Gameplay.route()) {
                if (b.length() >= SNAPSHOT_CHARS) break;
                b.append(row.head).append('\n');
                for (int i = 0; i < row.size() && b.length() < SNAPSHOT_CHARS; i++) {
                    b.append("  [").append(row.steps.get(i)).append("] ").append(row.pills.get(i)).append('\n');
                }
            }
        } catch (Throwable t) {
            b.append("(panel unavailable: ").append(t).append(")\n");
        }
        return b.toString();
    }

    private static String bounded(String text) {
        return text.length() <= SNAPSHOT_CHARS ? text : text.substring(0, SNAPSHOT_CHARS) + "\n[truncated]\n";
    }

    /** Keep complete lines at the cut, even when a read starts inside a UTF-8 character. */
    private static String fileText(File file, boolean tail) {
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return "(missing)\n";
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long len = in.length();
            int n = (int) Math.min(len, tail ? LOG_TAIL_BYTES : SETTINGS_BYTES);
            byte[] bytes = new byte[n];
            int from = 0;
            if (tail && len > n) in.seek(len - n - 1);
            boolean partial = tail && len > n && in.read() != '\n';
            in.readFully(bytes);
            if (partial) {
                while (from < n && bytes[from++] != '\n') { }
            } else if (!tail && len > n) {
                while (n > 0 && bytes[n - 1] != '\n') n--;
            }
            String text = new String(bytes, from, n - from, StandardCharsets.UTF_8);
            if (len <= n) return text;
            return tail ? "[earlier lines omitted]\n" + text : text + "[truncated]\n";
        } catch (IOException e) {
            return "(unreadable: " + e + ")\n";
        }
    }

    private static void putText(ZipOutputStream out, String name, String text, String home)
            throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(sanitize(text, home).getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    /** Replaces the home directory (and the bare user name) so a public issue carries no identity. */
    static String sanitize(String text, String home) {
        if (text == null) {
            return "";
        }
        String s = text;
        if (home != null && home.length() > 2) {
            // Stack traces, property values and URIs can use mixed case, escaped or forward slashes.
            int flags = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
            String path = Pattern.quote(home.replace('\\', '/')).replace("/", "\\E[/\\\\]+\\Q");
            s = Pattern.compile(path, flags).matcher(s).replaceAll("%USERPROFILE%");
            int cut = Math.max(home.lastIndexOf('\\'), home.lastIndexOf('/'));
            String user = cut >= 0 ? home.substring(cut + 1) : home;
            if (user.length() >= 3) {
                s = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(user) + "(?![\\p{L}\\p{N}])", flags)
                        .matcher(s).replaceAll("%USER%");
            }
        }
        return s;
    }

    private static void reveal(File zip) {
        try {
            String path = zip.getAbsolutePath();
            ProcessBuilder pb = new ProcessBuilder("explorer.exe", "/select," + path);
            pb.redirectErrorStream(true);
            pb.start();
        } catch (Throwable t) {
            Log.info("report reveal skipped: " + t);
        }
    }

}
