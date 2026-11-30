package io.github.luckyguys2.blockdead.loader;

import com.destroystokyo.paper.event.server.ServerExceptionEvent;
import com.destroystokyo.paper.exception.ServerException;
import com.destroystokyo.paper.exception.ServerPluginException;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/** 계속 켜져 있는 로더. 게임 내용은 모두 게임 모듈에 있다. */
public final class BlockDeadPlugin extends JavaPlugin implements Listener {

    private ErrorStore errors;
    private ModuleFiles files;
    private ModuleManager modules;
    private Updater updater;
    private Messenger messenger;
    private boolean debug;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        errors = new ErrorStore(getDataFolder().toPath().resolve("errors"), getLogger()::warning);
        messenger = new Messenger(this);
        files = new ModuleFiles(getDataFolder().toPath());
        files.cleanRunning();
        modules = new ModuleManager(this, files);
        updater = new Updater(this, files, modules, messenger);

        PluginCommand command = getCommand("bd");
        BdCommand executor = new BdCommand(this, modules, updater, messenger);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        Bukkit.getPluginManager().registerEvents(this, this);

        if (java.nio.file.Files.exists(files.current())) {
            try {
                modules.load(files.current());
                getLogger().info("게임 모듈 " + modules.version() + " 켜짐");
            } catch (Exception error) {
                report("서버 시작 시 모듈 켜기", error);
            }
        } else {
            getLogger().info("게임 모듈이 없습니다. /bd update 를 입력해 받으세요.");
        }
    }

    @Override
    public void onDisable() {
        if (modules != null) {
            modules.unload();
        }
        if (errors != null) {
            errors.flush();
        }
    }

    /** 이벤트와 예약 작업에서 새어 나온 예외를 Paper 가 알려 준다. */
    @EventHandler
    public void onServerException(ServerExceptionEvent event) {
        ServerException wrapped = event.getException();
        if (wrapped instanceof ServerPluginException ours && ours.getResponsiblePlugin() == this) {
            Throwable cause = ours.getCause() == null ? ours : ours.getCause();
            String where = ours.getMessage() == null ? "서버 이벤트" : ours.getMessage();
            // 서버가 이미 콘솔에 찍었으므로 기록과 알림만 한다.
            record(where, cause, false);
        }
    }

    void report(String where, Throwable error) {
        record(where, error, true);
    }

    private void record(String where, Throwable error, boolean console) {
        try {
            ErrorStore.Recorded recorded = errors.record(where, error, environment());
            ErrorStore.Entry entry = recorded.entry();
            if (console && (recorded.first() || entry.count % 100 == 0)) {
                getLogger().log(java.util.logging.Level.SEVERE,
                        "[BD 오류 #" + entry.id + "] " + where + " (" + entry.count + "회)", error);
            }
            if (recorded.first() || entry.count % 100 == 0) {
                messenger.notifyError(entry);
            }
        } catch (Throwable failure) {
            // 오류 기록 자체가 실패해도 게임은 멈추지 않게 한다.
            getLogger().log(java.util.logging.Level.SEVERE, "오류 기록 실패", failure);
        }
    }

    private String environment() {
        String game = modules == null ? "없음" : modules.version();
        return "버전: loader " + getPluginMeta().getVersion() + " / game " + game
                + " / " + Bukkit.getName() + " " + Bukkit.getVersion()
                + "\nJava: " + System.getProperty("java.version")
                + " / OS: " + System.getProperty("os.name")
                + "\n접속 인원: " + Bukkit.getOnlinePlayers().size();
    }

    ErrorStore errors() {
        return errors;
    }

    boolean isDebug() {
        return debug;
    }

    void setDebug(boolean enabled) {
        debug = enabled;
    }

    void debug(String line) {
        if (debug) {
            errors.event("[debug] " + line);
            getLogger().info("[debug] " + line);
        }
    }
}
