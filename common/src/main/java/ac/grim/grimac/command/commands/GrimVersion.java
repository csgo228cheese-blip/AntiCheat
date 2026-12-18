package ac.grim.grimac.command.commands;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.command.BuildableCommand;
import ac.grim.grimac.platform.api.manager.cloud.CloudPlatformCommandArguments;
import ac.grim.grimac.platform.api.sender.Sender;
import ac.grim.grimac.utils.anticheat.LogUtil;
import ac.grim.grimac.utils.anticheat.MessageUtil;
import ac.grim.grimac.utils.common.arguments.CommonGrimArguments;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.incendo.cloud.CommandManager;
import org.incendo.cloud.context.CommandContext;
import org.jetbrains.annotations.NotNull;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public class GrimVersion implements BuildableCommand {

    private static final String REPOSITORY = "csgo228cheese-blip/AntiCheat";
    private static final String LATEST_RELEASE_URL = "https://api.github.com/repos/" + REPOSITORY + "/releases/latest";
    private static final String RELEASES_PAGE = "https://github.com/" + REPOSITORY + "/releases";
    private static final AtomicReference<Component> updateMessage = new AtomicReference<>();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.of(CommonGrimArguments.URL_TIMEOUT.value(), ChronoUnit.MILLIS))
            .build();
    private static long lastCheck;

    public static void checkForUpdatesAsync(Sender sender) {
        checkForUpdatesAsync(sender, true);
    }

    /**
     * @param interactive true for an explicit /grim version request; false for the startup check,
     *                    which stays quiet when the repository has no published release yet.
     */
    public static void checkForUpdatesAsync(Sender sender, boolean interactive) {
        String current = GrimAPI.INSTANCE.getExternalAPI().getGrimVersion();
        sender.sendMessage(Component.text()
                .append(Component.text("AntiCheat Version: ").color(NamedTextColor.GRAY))
                .append(Component.text(current).color(NamedTextColor.AQUA))
                .build());
        // use cached message if last check was less than 1 minute ago
        final long now = System.currentTimeMillis();
        if (now - lastCheck < 60000) {
            Component message = updateMessage.get();
            if (message != null) sender.sendMessage(message);
            return;
        }
        lastCheck = now;
        GrimAPI.INSTANCE.getScheduler().getAsyncScheduler().runNow(GrimAPI.INSTANCE.getGrimPlugin(), () -> checkForUpdates(sender, interactive));
    }

    private static void checkForUpdates(Sender sender, boolean interactive) {
        String current = GrimAPI.INSTANCE.getExternalAPI().getGrimVersion();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(LATEST_RELEASE_URL))
                    .GET()
                    .header("User-Agent", "AntiCheat/" + current)
                    .header("Accept", "application/vnd.github+json")
                    .timeout(Duration.of(CommonGrimArguments.URL_TIMEOUT.value(), ChronoUnit.MILLIS))
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            final int statusCode = response.statusCode();
            if (statusCode == 404) {
                // No release published yet: a normal state for a fresh repository, not an error.
                if (interactive) {
                    sender.sendMessage(Component.text()
                            .append(MessageUtil.miniMessage("%prefix%"))
                            .append(Component.text(" No published AntiCheat release yet — running a development build.")
                                    .color(NamedTextColor.GRAY))
                            .build());
                }
                return;
            }
            if (statusCode < 200 || statusCode >= 300) {
                LogUtil.warn("Failed to check latest AntiCheat version: GitHub API responded with status code " + statusCode);
                if (interactive) {
                    Component msg = updateMessage.get();
                    sender.sendMessage(Objects.requireNonNullElseGet(msg, () -> Component.text()
                            .append(MessageUtil.miniMessage("%prefix%"))
                            .append(Component.text(" Failed to check latest AntiCheat version. Update server responded with status code: ")
                                    .color(NamedTextColor.YELLOW))
                            .append(Component.text(statusCode)
                                    .color(getColorForStatusCode(statusCode))
                                    .decorate(TextDecoration.BOLD))
                            .build()));
                }
                return;
            }
            // Using old JsonParser method, as old versions of Gson don't include the static one
            JsonObject object = new JsonParser().parse(response.body()).getAsJsonObject();
            String downloadPage = getJsonString(object, "html_url", RELEASES_PAGE);
            String latest = stripLeadingV(getJsonString(object, "tag_name", "Unknown"));
            Status status = Status.SemVer.getVersionStatus(current, latest);
            Component msg = switch (status) {
                case AHEAD ->
                        Component.text("You are using a development version of AntiCheat").color(NamedTextColor.LIGHT_PURPLE);
                case UPDATED ->
                        Component.text("You are using the latest version of AntiCheat").color(NamedTextColor.GREEN);
                case OUTDATED -> Component.text()
                        .append(Component.text("New AntiCheat version found!").color(NamedTextColor.AQUA))
                        .append(Component.text(" Version ").color(NamedTextColor.GRAY))
                        .append(Component.text(latest).color(NamedTextColor.GRAY).decorate(TextDecoration.ITALIC))
                        .append(Component.text(" is available to be downloaded here: ").color(NamedTextColor.GRAY))
                        .append(Component.text(downloadPage).color(NamedTextColor.GRAY).decorate(TextDecoration.UNDERLINED)
                                .clickEvent(ClickEvent.openUrl(downloadPage)))
                        .build();
                case UNKNOWN ->
                        Component.text("You are using an unknown AntiCheat version.").color(NamedTextColor.RED);
            };
            updateMessage.set(msg);
            sender.sendMessage(msg);
        } catch (Exception e) {
            LogUtil.warn("Failed to check latest AntiCheat version: " + e);
            if (interactive) {
                sender.sendMessage(Component.text("Failed to check latest version.").color(NamedTextColor.RED));
            }
        }
    }

    private static String stripLeadingV(String tag) {
        return tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
    }

    private static String getJsonString(JsonObject object, String key, String defaultValue) {
        return object.has(key) ? object.get(key).getAsString() : defaultValue;
    }

    private static NamedTextColor getColorForStatusCode(int code) {
        if (code >= 500) { // Server Errors (e.g., 500, 503)
            return NamedTextColor.RED;
        } else if (code >= 400) { // Client Errors (e.g., 403, 404)
            return NamedTextColor.RED;
        } else if (code >= 300) { // Redirection (e.g., 301, 302)
            return NamedTextColor.YELLOW;
        } else if (code >= 200) { // Success (e.g., 200, 201)
            return NamedTextColor.GREEN;
        }
        return NamedTextColor.GRAY; // Default for 1xx codes or others
    }

    @Override
    public void register(CommandManager<Sender> commandManager, CloudPlatformCommandArguments arguments) {
        commandManager.command(
                commandManager.commandBuilder("grim", "grimac")
                        .literal("version")
                        .permission("grim.version")
                        .handler(this::handleVersion)
        );
    }

    private void handleVersion(@NotNull CommandContext<Sender> context) {
        Sender sender = context.sender();
        checkForUpdatesAsync(sender);
    }


    private enum Status {
        AHEAD,
        UPDATED,
        OUTDATED,
        UNKNOWN;

        private static class SemVer {

            public static Status getVersionStatus(String current, String latest) {
                try {
                    var cmp = compareSemver(current, latest);
                    if (cmp == 0) {
                        return Status.UPDATED;
                    }
                    if (cmp < 0) {
                        return Status.OUTDATED;
                    }
                    return Status.AHEAD;
                } catch (Exception ignored) {}
                return Status.UNKNOWN;
            }

            public static String normalizeCoreVersion(String version) {
                String trimmed = version.trim();
                String[] dashParts = trimmed.split("-");
                String[] plusParts = dashParts[0].split("\\+");
                return plusParts[0];
            }

            public static int[] parseVersion(String version) {
                String core = normalizeCoreVersion(version);
                if (core.isEmpty()) return null;
                String[] parts = core.split("\\.");
                if (parts.length < 1) return null;

                int major = parseInt(parts[0]);
                int minor = parts.length > 1 ? parseInt(parts[1]) : 0;
                int patch = parts.length > 2 ? parseInt(parts[2]) : 0;

                if (major < 0 || minor < 0 || patch < 0) {
                    return null;
                }

                return new int[] { major, minor, patch };
            }

            private static int parseInt(String str) {
                try {
                    return Integer.parseInt(str);
                } catch (NumberFormatException e) {
                    return -1;
                }
            }

            public static int compareSemver(String a, String b) {
                int[] pa = parseVersion(a);
                int[] pb = parseVersion(b);
                if (pa == null || pb == null) return 0;

                for (int i = 0; i < 3; i++) {
                    if (pa[i] < pb[i]) return -1;
                    if (pa[i] > pb[i]) return 1;
                }
                return 0;
            }
        }
    }
}
