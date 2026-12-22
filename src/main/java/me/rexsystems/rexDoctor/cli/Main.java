package me.rexsystems.rexDoctor.cli;

import me.rexsystems.rexDoctor.Checkup;
import me.rexsystems.rexDoctor.diagnosis.Diagnosis;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.files.ServerFiles;
import me.rexsystems.rexDoctor.profile.LagAnalyzer;
import me.rexsystems.rexDoctor.profile.LagProfile;
import me.rexsystems.rexDoctor.report.HtmlReport;
import me.rexsystems.rexDoctor.report.TextReport;
import me.rexsystems.rexDoctor.spark.SparkLink;
import me.rexsystems.rexDoctor.spark.SparkProfile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the doctor from a terminal, for servers that do not start anymore.
 */
public final class Main {

    private static final String USAGE = """
            RexDoctor finds out what is wrong with a Minecraft server that is not running.

            Usage: java -jar RexDoctor.jar [server folder] [options]

              --logs <n>             read the last n log files (default 1)
              --spark <link or file> also explain a spark profile
              --html <file>          write a report to this file
              --help                 show this text

            The server folder is the one with server.properties in it. Without one, the current folder is used.
            Nothing in the server folder is changed.""";

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        Path folder = null;
        Path html = null;
        String spark = null;
        int logs = 1;
        try {
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--help", "-h" -> {
                        System.out.println(USAGE);
                        return 0;
                    }
                    case "--logs" -> logs = Math.clamp(Integer.parseInt(value(args, ++i)), 1, 50);
                    case "--spark" -> spark = value(args, ++i);
                    case "--html" -> html = Path.of(value(args, ++i));
                    default -> {
                        if (args[i].startsWith("--") || folder != null) {
                            throw new IllegalArgumentException("Unknown option: " + args[i]);
                        }
                        folder = Path.of(args[i]);
                    }
                }
            }
        } catch (IllegalArgumentException ex) {
            System.err.println((ex instanceof NumberFormatException ? "--logs needs a number" : ex.getMessage()) + "\n\n" + USAGE);
            return 2;
        }

        // Double-clicking the jar inside plugins/ should work as well.
        Path root = (folder == null ? Path.of("") : folder).toAbsolutePath().normalize();
        ServerFiles files = new ServerFiles(root);
        if (!files.looksLikeServer() && root.getParent() != null && root.endsWith("plugins")) {
            root = root.getParent();
            files = new ServerFiles(root);
        }
        if (!files.looksLikeServer() && spark == null) {
            System.err.println("There is no Minecraft server in " + root + "\n\n" + USAGE);
            return 2;
        }

        try {
            Checkup checkup = new Checkup(files);
            List<Finding> findings = new ArrayList<>();
            LagProfile profile = null;
            if (files.looksLikeServer()) {
                findings.addAll(checkup.crashes(5, Duration.ofDays(14)));
                findings.addAll(checkup.logs(logs, 64 << 20));
                findings.addAll(checkup.plugins(0, false));
                findings.addAll(checkup.settings());
            }
            if (spark != null) {
                SparkProfile loaded = SparkProfile.read(load(spark), checkup.index());
                profile = loaded.lag();
                findings.addAll(LagAnalyzer.analyze(profile));
            }
            String subject = root.getFileName() == null ? root.toString() : root.getFileName().toString();
            Diagnosis diagnosis = new Diagnosis(Instant.now(), subject, findings, null, profile, List.of());
            System.out.print(new TextReport(System.console() != null && System.getenv("NO_COLOR") == null).render(diagnosis));
            if (html != null) {
                Files.writeString(html, HtmlReport.render(diagnosis));
                System.out.println("Report: " + html.toAbsolutePath());
            }
            return 0;
        } catch (IOException ex) {
            System.err.println("That did not work: " + ex.getMessage());
            return 1;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return 1;
        }
    }

    private static byte[] load(String spark) throws IOException, InterruptedException {
        Path file = Path.of(spark.replace("https://", ""));
        if (Files.isRegularFile(file)) {
            return Files.readAllBytes(file);
        }
        String code = SparkLink.code(spark).orElseThrow(() -> new IOException("\"" + spark + "\" is neither a file nor a spark link"));
        return SparkLink.download(code);
    }

    private static String value(String[] args, int index) {
        if (index >= args.length) {
            throw new IllegalArgumentException(args[index - 1] + " needs a value");
        }
        return args[index];
    }
}
