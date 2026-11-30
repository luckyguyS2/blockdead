package io.github.luckyguys2.blockdead.loader;

import io.github.luckyguys2.blockdead.api.GameModule;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.scheduler.BukkitTask;

/** /bd update 와 /bd rollback 의 흐름. */
final class Updater {

    private static final String LOCAL_FILE = "update/blockdead-game.jar";

    private final BlockDeadPlugin plugin;
    private final ModuleFiles files;
    private final ModuleManager modules;
    private final Messenger messenger;
    private boolean busy;
    private BukkitTask waiting;
    private Path waitingFile;
    private Path waitingLocal;

    Updater(BlockDeadPlugin plugin, ModuleFiles files, ModuleManager modules, Messenger messenger) {
        this.plugin = plugin;
        this.files = files;
        this.modules = modules;
        this.messenger = messenger;
    }

    void update(CommandSender sender, boolean now) {
        if (busy) {
            if (now && waiting != null) {
                waiting.cancel();
                waiting = null;
                apply(sender, waitingFile, waitingLocal);
            } else {
                messenger.warn(sender, waiting != null
                        ? "경기 종료를 기다리는 중입니다. 바로 적용하려면 /bd update now"
                        : "이미 업데이트 중입니다.");
            }
            return;
        }
        busy = true;
        try {
            Path candidate = files.temp("candidate.jar");
            Path local = plugin.getDataFolder().toPath().resolve(LOCAL_FILE);
            if (Files.exists(local)) {
                messenger.info(sender, "update 폴더의 파일을 적용합니다.");
                Files.copy(local, candidate, StandardCopyOption.REPLACE_EXISTING);
                ready(sender, candidate, local, now);
                return;
            }
            String repository = plugin.getConfig().getString("repository");
            messenger.info(sender, "GitHub 에서 새 버전을 확인합니다...");
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    Downloader.downloadLatest(repository, candidate);
                    Bukkit.getScheduler().runTask(plugin, () -> ready(sender, candidate, null, now));
                } catch (Exception error) {
                    Bukkit.getScheduler().runTask(plugin, () -> fail(sender, "내려받기", error));
                }
            });
        } catch (IOException error) {
            fail(sender, "업데이트 준비", error);
        }
    }

    void rollback(CommandSender sender) {
        if (busy) {
            messenger.warn(sender, "업데이트 중에는 되돌릴 수 없습니다.");
            return;
        }
        if (!Files.exists(files.previous())) {
            messenger.warn(sender, "되돌릴 이전 버전이 없습니다.");
            return;
        }
        busy = true;
        try {
            Path candidate = files.temp("candidate.jar");
            Files.copy(files.previous(), candidate, StandardCopyOption.REPLACE_EXISTING);
            apply(sender, candidate, null);
        } catch (IOException error) {
            fail(sender, "되돌리기", error);
        }
    }

    private void ready(CommandSender sender, Path candidate, Path local, boolean now) {
        try {
            if (files.isCurrent(candidate) && modules.module() != null) {
                Files.deleteIfExists(candidate);
                if (local != null) {
                    Files.deleteIfExists(local);
                }
                busy = false;
                messenger.result(sender, true, "이미 최신 버전입니다: " + modules.version());
                return;
            }
        } catch (IOException error) {
            fail(sender, "파일 비교", error);
            return;
        }
        if (!now && matchRunning()) {
            waitingFile = candidate;
            waitingLocal = local;
            messenger.info(sender, "경기 중이라 끝난 뒤에 적용합니다. 바로 적용: /bd update now");
            waiting = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                if (!matchRunning()) {
                    waiting.cancel();
                    waiting = null;
                    apply(sender, candidate, local);
                }
            }, 20L, 20L);
            return;
        }
        apply(sender, candidate, local);
    }

    private boolean matchRunning() {
        GameModule module = modules.module();
        if (module == null) {
            return false;
        }
        try {
            return module.isMatchRunning();
        } catch (Throwable error) {
            plugin.report("경기 상태 확인", error);
            return false;
        }
    }

    private void apply(CommandSender sender, Path candidate, Path local) {
        try {
            files.install(candidate, modules);
            if (local != null) {
                Files.deleteIfExists(local);
            }
            messenger.result(sender, true, "적용 완료: 게임 모듈 " + modules.version());
        } catch (ModuleFiles.InstallFailed failed) {
            setAside(local);
            plugin.report("새 버전 켜기", failed.getCause());
            messenger.result(sender, false, failed.restored
                    ? "새 버전이 켜지지 않아 이전 버전으로 되돌렸습니다. /bd errors"
                    : "새 버전이 켜지지 않았습니다. /bd errors");
        } catch (IOException error) {
            plugin.report("파일 교체", error);
            messenger.result(sender, false, "파일을 바꾸지 못했습니다. /bd errors");
        } finally {
            try {
                Files.deleteIfExists(candidate);
            } catch (IOException ignored) {
                // 다음 업데이트 때 덮어쓴다.
            }
            busy = false;
        }
    }

    /** 켜지지 않은 로컬 파일이 다음 업데이트 때 또 적용되지 않게 이름을 바꾼다. */
    private void setAside(Path local) {
        if (local == null) {
            return;
        }
        try {
            Files.move(local, local.resolveSibling(local.getFileName() + ".failed"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            plugin.report("실패한 파일 치우기", error);
        }
    }

    private void fail(CommandSender sender, String where, Exception error) {
        busy = false;
        plugin.report(where, error);
        messenger.result(sender, false, where + " 실패: " + error.getMessage());
    }
}
