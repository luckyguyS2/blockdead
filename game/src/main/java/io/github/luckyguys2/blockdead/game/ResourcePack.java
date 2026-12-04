package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.ModuleContext;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** GitHub Releases 에 함께 게시된 리소스팩을 접속한 사람에게 보낸다. */
final class ResourcePack {

    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("blockdead-pack".getBytes(StandardCharsets.UTF_8));
    private static final String ASSET = "blockdead-pack.zip";

    private final ModuleContext ctx;
    private volatile ResourcePackRequest request;
    private volatile boolean closed;
    private String status = "준비 중";

    ResourcePack(ModuleContext ctx) {
        this.ctx = ctx;
    }

    /** 해시를 비동기로 받아 온 뒤 접속 중인 모두에게 보낸다. */
    void load(boolean enabled, boolean required) {
        request = null;
        if (!enabled) {
            status = "꺼짐 (game.yml)";
            return;
        }
        String repository = ctx.plugin().getConfig().getString("repository", "");
        String version = version();
        String base = version.contains("dev") || version.isBlank()
                ? "https://github.com/" + repository + "/releases/latest/download/"
                : "https://github.com/" + repository + "/releases/download/v" + version + "/";
        status = "해시 받는 중";
        Bukkit.getScheduler().runTaskAsynchronously(ctx.plugin(), () -> {
            try (HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(15))
                    .build()) {
                HttpResponse<String> response = client.send(
                        HttpRequest.newBuilder(URI.create(base + ASSET + ".sha1"))
                                .timeout(Duration.ofSeconds(30))
                                .header("User-Agent", "BlockDead")
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    throw new IllegalStateException("리소스팩 해시를 받지 못했습니다 (HTTP " + response.statusCode() + ")");
                }
                String hash = response.body().strip().split("\\s+")[0];
                ResourcePackRequest built = ResourcePackRequest.resourcePackRequest()
                        .packs(ResourcePackInfo.resourcePackInfo(PACK_ID, URI.create(base + ASSET), hash))
                        .prompt(Component.text("블록 데드의 발전기, 갈고리 모양을 위한 리소스팩입니다.",
                                NamedTextColor.GOLD))
                        .required(required)
                        .replace(true)
                        .build();
                Bukkit.getScheduler().runTask(ctx.plugin(), () -> {
                    if (closed) {
                        return;
                    }
                    request = built;
                    status = "준비됨 (" + hash.substring(0, 8) + ")";
                    Bukkit.getOnlinePlayers().forEach(this::send);
                });
            } catch (Exception error) {
                Bukkit.getScheduler().runTask(ctx.plugin(), () -> {
                    if (!closed) {
                        status = "실패: " + error.getMessage();
                        ctx.report("리소스팩 준비", error);
                    }
                });
            }
        });
    }

    void send(Player player) {
        ResourcePackRequest current = request;
        if (current != null) {
            player.sendResourcePacks(current);
        }
    }

    String status() {
        return status;
    }

    void close() {
        closed = true;
    }

    private static String version() {
        try (InputStream in = ResourcePack.class.getClassLoader().getResourceAsStream("blockdead-version.txt")) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (Exception e) {
            return "";
        }
    }
}
