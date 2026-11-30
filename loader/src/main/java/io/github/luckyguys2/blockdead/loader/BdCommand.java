package io.github.luckyguys2.blockdead.loader;

import io.github.luckyguys2.blockdead.api.GameModule;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabExecutor;

/** /bd 명령어. 모르는 하위 명령어는 게임 모듈에 넘긴다. */
final class BdCommand implements TabExecutor {

    private static final List<String> ADMIN_COMMANDS = List.of(
            "update", "rollback", "reload", "version", "errors", "error", "report", "debug");

    private final BlockDeadPlugin plugin;
    private final ModuleManager modules;
    private final Updater updater;
    private final Messenger messenger;

    BdCommand(BlockDeadPlugin plugin, ModuleManager modules, Updater updater, Messenger messenger) {
        this.plugin = plugin;
        this.modules = modules;
        this.updater = updater;
        this.messenger = messenger;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            handle(sender, args);
        } catch (Throwable error) {
            plugin.report("명령어 /bd " + String.join(" ", args), error);
            messenger.warn(sender, "명령어 실행 중 오류가 났습니다. /bd errors");
        }
        return true;
    }

    private void handle(CommandSender sender, String[] args) throws Exception {
        if (args.length == 0) {
            help(sender);
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        plugin.errors().event(sender.getName() + " 명령어: /bd " + String.join(" ", args));
        // 로더 명령어는 관리용이다. 나머지는 게임 모듈이 권한을 확인한다.
        if (ADMIN_COMMANDS.contains(sub) && !sender.hasPermission(Messenger.ADMIN)) {
            messenger.warn(sender, "OP 만 사용할 수 있습니다.");
            return;
        }
        switch (sub) {
            case "update" -> updater.update(sender, args.length > 1 && args[1].equalsIgnoreCase("now"));
            case "rollback" -> updater.rollback(sender);
            case "reload" -> reload(sender);
            case "version" -> messenger.info(sender, "로더 " + plugin.getPluginMeta().getVersion()
                    + " / 게임 " + modules.version());
            case "errors" -> errors(sender, args);
            case "error" -> error(sender, args);
            case "report" -> report(sender);
            case "debug" -> {
                plugin.setDebug(args.length > 1 ? args[1].equalsIgnoreCase("on") : !plugin.isDebug());
                messenger.success(sender, "상세 기록 " + (plugin.isDebug() ? "켜짐" : "꺼짐"));
            }
            default -> {
                GameModule module = modules.module();
                if (module == null || !module.command(sender, args)) {
                    messenger.warn(sender, "모르는 명령어입니다. /bd 로 목록을 확인하세요.");
                }
            }
        }
    }

    private void help(CommandSender sender) {
        messenger.info(sender, "블록 데드 (게임 " + modules.version() + ")");
        sender.sendMessage(Component.text()
                .append(messenger.runButton("참가", "/bd join"))
                .append(Component.space())
                .append(messenger.runButton("나가기", "/bd leave"))
                .build());
        if (!sender.hasPermission(Messenger.ADMIN)) {
            return;
        }
        sender.sendMessage(Component.text()
                .append(messenger.runButton("업데이트", "/bd update"))
                .append(Component.space())
                .append(messenger.runButton("설정 다시 읽기", "/bd reload"))
                .append(Component.space())
                .append(messenger.runButton("오류 목록", "/bd errors"))
                .append(Component.space())
                .append(messenger.runButton("이전 버전으로", "/bd rollback"))
                .build());
    }

    private void reload(CommandSender sender) throws Exception {
        plugin.reloadConfig();
        GameModule module = modules.module();
        if (module != null) {
            module.reload();
        }
        messenger.success(sender, "설정을 다시 읽었습니다.");
    }

    private void errors(CommandSender sender, String[] args) {
        if (args.length > 1 && args[1].equalsIgnoreCase("clear")) {
            messenger.success(sender, plugin.errors().clear() + "건을 지웠습니다.");
            return;
        }
        List<ErrorStore.Entry> list = plugin.errors().list();
        if (list.isEmpty()) {
            messenger.success(sender, "기록된 오류가 없습니다.");
            return;
        }
        messenger.info(sender, "최근 오류 " + Math.min(10, list.size()) + "건 (전체 " + list.size() + "건)");
        for (ErrorStore.Entry entry : list.subList(0, Math.min(10, list.size()))) {
            sender.sendMessage(Component.text("#" + entry.id + " x" + entry.count + " ", NamedTextColor.GRAY)
                    .append(Component.text(entry.summary + " ", NamedTextColor.WHITE))
                    .append(messenger.runButton("보기", "/bd error " + entry.id))
                    .append(Component.space())
                    .append(messenger.copyButton("복사", entry.report())));
        }
    }

    private void error(CommandSender sender, String[] args) {
        int id;
        try {
            id = Integer.parseInt(args.length > 1 ? args[1] : "");
        } catch (NumberFormatException e) {
            messenger.warn(sender, "사용법: /bd error 번호");
            return;
        }
        plugin.errors().get(id).ifPresentOrElse(entry -> {
            if (sender instanceof ConsoleCommandSender) {
                sender.sendMessage(entry.report());
                return;
            }
            messenger.info(sender, "오류 #" + entry.id + " (" + entry.count + "회)");
            entry.body.lines().limit(12).forEach(line ->
                    sender.sendMessage(Component.text(line, NamedTextColor.GRAY)));
            sender.sendMessage(messenger.copyButton("전체 보고서 복사", entry.report()));
        }, () -> messenger.warn(sender, "그런 번호의 오류가 없습니다."));
    }

    private void report(CommandSender sender) throws IOException {
        Path file = plugin.errors().writeReport(10);
        messenger.success(sender, "저장했습니다: plugins/BlockDead/errors/" + file.getFileName());
        sender.sendMessage(messenger.copyButton("보고서 복사", java.nio.file.Files.readString(file)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission(Messenger.ADMIN);
        GameModule module = modules.module();
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            if (admin) {
                options.addAll(ADMIN_COMMANDS);
            }
            if (module != null) {
                options.addAll(module.complete(sender, args));
            }
        } else if (!ADMIN_COMMANDS.contains(args[0])) {
            if (module != null) {
                options.addAll(module.complete(sender, args));
            }
        } else if (admin && args.length == 2) {
            switch (args[0]) {
                case "update" -> options.add("now");
                case "debug" -> options.addAll(List.of("on", "off"));
                case "errors" -> options.add("clear");
                case "error" -> plugin.errors().list().forEach(e -> options.add(String.valueOf(e.id)));
                default -> {
                }
            }
        }
        String typed = args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        return options.stream().filter(option -> option.startsWith(typed)).toList();
    }
}
