package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.GameModule;
import io.github.luckyguys2.blockdead.api.ModuleContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** 게임 모듈의 시작점. 1단계는 업데이트와 오류 로그를 시험하는 최소 기능만 있다. */
public final class BlockDeadGame implements GameModule, Listener {

    private ModuleContext context;
    private YamlConfiguration messages = new YamlConfiguration();

    @Override
    public void enable(ModuleContext context) throws Exception {
        this.context = context;
        reload();
        context.listen(this);
        context.event("게임 모듈 켜짐");
    }

    @Override
    public void disable() {
        context.event("게임 모듈 꺼짐");
    }

    @Override
    public void reload() throws IOException, InvalidConfigurationException {
        Path file = context.dataFolder().resolve("messages.yml");
        if (Files.notExists(file)) {
            Files.createDirectories(file.getParent());
            try (InputStream defaults =
                    BlockDeadGame.class.getClassLoader().getResourceAsStream("messages.yml")) {
                if (defaults == null) {
                    throw new IOException("기본 messages.yml 이 없습니다.");
                }
                Files.copy(defaults, file);
            }
        }
        YamlConfiguration loaded = new YamlConfiguration();
        loaded.load(file.toFile());
        messages = loaded;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        String welcome = messages.getString("welcome", "");
        if (!welcome.isBlank()) {
            event.getPlayer().sendMessage(Component.text(welcome, NamedTextColor.GOLD));
        }
    }

    @Override
    public boolean command(CommandSender sender, String[] args) {
        switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "hello" -> {
                sender.sendMessage(Component.text(
                        messages.getString("hello", "안녕하세요"), NamedTextColor.GOLD));
                return true;
            }
            case "testerror" -> {
                context.event("시험용 오류를 냅니다");
                if (args.length > 1 && args[1].equalsIgnoreCase("task")) {
                    context.runLater(() -> {
                        throw new IllegalStateException("시험용 오류 (예약 작업)");
                    }, 20L);
                    sender.sendMessage(Component.text("1초 뒤 오류가 납니다.", NamedTextColor.GRAY));
                    return true;
                }
                throw new IllegalStateException("시험용 오류 (명령어)");
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public List<String> subcommands() {
        return List.of("hello", "testerror");
    }

    @Override
    public boolean isMatchRunning() {
        return false;
    }
}
