package us.dingl.VowSMPPlugin.Culling;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import us.dingl.VowSMPPlugin.ConfigKey;
import us.dingl.VowSMPPlugin.VowSMPPlugin;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/// posts messages to the Discord webhook in config. The URL is a secret (anyone who has it can post), so it's
/// only ever read from the server's config, never built in.
public final class DiscordWebhook {

    private final VowSMPPlugin plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    DiscordWebhook(VowSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isSet() {
        return !url().isBlank();
    }

    private String url() {
        return plugin.getConfig().getString(ConfigKey.CULLING_WEBHOOK.getPath(), "");
    }

    /// names with underscores would otherwise turn into italics
    static String escape(String name) {
        return name.replace("_", "\\_");
    }

    /// sends in the background. Failures only go to the console
    public void send(String message) {
        if (!isSet()) {
            plugin.getLogger().warning("No Culling Games webhook set, not sending: " + message);
            return;
        }

        JsonObject body = new JsonObject();
        body.addProperty("content", message);
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray()); // nothing in a message should ever ping anyone
        body.add("allowed_mentions", mentions);

        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url()))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "VowSMPPlugin")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
                if (error != null) {
                    plugin.getLogger().warning("Webhook failed: " + error);
                } else if (response.statusCode() / 100 != 2) {
                    plugin.getLogger().warning("Webhook returned " + response.statusCode());
                }
            });
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("The Culling Games webhook isn't a usable URL");
        }
    }
}
