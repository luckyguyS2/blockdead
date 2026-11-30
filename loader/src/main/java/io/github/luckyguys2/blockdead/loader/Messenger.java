package io.github.luckyguys2.blockdead.loader;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** 채팅에 보여 주는 안내와 버튼. */
final class Messenger {

    static final String ADMIN = "blockdead.admin";
    private static final int COPY_LIMIT = 20_000;

    private final BlockDeadPlugin plugin;

    Messenger(BlockDeadPlugin plugin) {
        this.plugin = plugin;
    }

    void info(CommandSender to, String text) {
        to.sendMessage(prefix().append(Component.text(text, NamedTextColor.WHITE)));
    }

    void success(CommandSender to, String text) {
        to.sendMessage(prefix().append(Component.text(text, NamedTextColor.GREEN)));
    }

    void warn(CommandSender to, String text) {
        to.sendMessage(prefix().append(Component.text(text, NamedTextColor.RED)));
    }

    /** 명령한 사람과, 다르다면 콘솔에도 알린다. */
    void result(CommandSender to, boolean ok, String text) {
        if (ok) {
            success(to, text);
        } else {
            warn(to, text);
        }
        if (to instanceof Player) {
            plugin.getLogger().info(text);
        }
    }

    Component runButton(String label, String command) {
        return Component.text("[" + label + "]", NamedTextColor.AQUA)
                .clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(command)));
    }

    Component copyButton(String label, String content) {
        String clipped = content.length() > COPY_LIMIT
                ? content.substring(0, COPY_LIMIT) + "\n(이하 생략)"
                : content;
        return Component.text("[" + label + "]", NamedTextColor.YELLOW)
                .clickEvent(ClickEvent.copyToClipboard(clipped))
                .hoverEvent(HoverEvent.showText(Component.text("클릭하면 클립보드에 복사됩니다")));
    }

    void notifyError(ErrorStore.Entry entry) {
        Component message = prefix()
                .append(Component.text("오류 #" + entry.id + " (" + entry.count + "회) ", NamedTextColor.RED))
                .append(runButton("보기", "/bd error " + entry.id))
                .append(Component.space())
                .append(copyButton("복사", entry.report()));
        Bukkit.getOnlinePlayers().stream()
                .filter(player -> player.hasPermission(ADMIN))
                .forEach(player -> player.sendMessage(message));
    }

    static Component prefix() {
        return Component.text("[BD] ", NamedTextColor.DARK_RED);
    }
}
