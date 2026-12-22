package me.rexsystems.rexDoctor.spark;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads profiles from spark's own storage. Only a code is taken from the input, never a whole
 * address, so a command cannot make the server open some other website.
 */
public final class SparkLink {

    private static final Pattern LINK = Pattern.compile("(?:https?://)?(?:spark\\.lucko\\.me/)?#?([A-Za-z0-9]{6,20})/?(?:[?#].*)?");
    private static final String STORAGE = "https://spark-usercontent.lucko.me/";
    private static final int MAX_BYTES = 64 << 20;

    private SparkLink() {
    }

    public static Optional<String> code(String input) {
        Matcher matcher = LINK.matcher(input == null ? "" : input.strip());
        return matcher.matches() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    public static byte[] download(String code) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(STORAGE + code))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "RexDoctor")
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() == 404) {
                    throw new IOException("There is no profile with this code. Spark deletes old profiles after a while.");
                }
                if (response.statusCode() != 200) {
                    throw new IOException("Spark's website answered with error " + response.statusCode());
                }
                String type = response.headers().firstValue("Content-Type").orElse("");
                if (type.contains("spark-heap") || type.contains("spark-health")) {
                    throw new IOException("This link is a memory or health report. Only CPU profiles from /spark profiler can be read.");
                }
                byte[] bytes = body.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    throw new IOException("The profile is larger than 64 MB");
                }
                return bytes;
            }
        }
    }
}
