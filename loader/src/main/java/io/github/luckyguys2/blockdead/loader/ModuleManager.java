package io.github.luckyguys2.blockdead.loader;

import io.github.luckyguys2.blockdead.api.GameModule;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ServiceLoader;

/** 게임 모듈 jar 를 별도 클래스로더로 올리고 내린다. */
final class ModuleManager implements ModuleFiles.Host {

    private record Loaded(GameModule module, URLClassLoader classes, ModuleScope scope, Path copy) {}

    private final BlockDeadPlugin plugin;
    private final ModuleFiles files;
    private Loaded loaded;

    ModuleManager(BlockDeadPlugin plugin, ModuleFiles files) {
        this.plugin = plugin;
        this.files = files;
    }

    /** 켜져 있는 모듈. 없으면 null. */
    GameModule module() {
        return loaded == null ? null : loaded.module();
    }

    /** 켜져 있는 모듈의 버전. */
    String version() {
        if (loaded == null) {
            return "없음";
        }
        try (var in = loaded.classes().getResourceAsStream("blockdead-version.txt")) {
            return in == null ? "알 수 없음" : new String(in.readAllBytes()).strip();
        } catch (IOException e) {
            return "알 수 없음";
        }
    }

    @Override
    public void load(Path jar) throws Exception {
        unload();
        Path copy = files.runningCopy(jar);
        URLClassLoader classes = new URLClassLoader(
                "blockdead-game", new URL[] {copy.toUri().toURL()}, getClass().getClassLoader());
        ModuleScope scope = new ModuleScope(plugin);
        try {
            GameModule module = ServiceLoader.load(GameModule.class, classes)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("게임 모듈 파일이 아닙니다."));
            module.enable(scope);
            loaded = new Loaded(module, classes, scope, copy);
        } catch (Throwable failure) {
            scope.close();
            release(classes, copy);
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException("모듈을 켜는 중 오류", failure);
        }
    }

    @Override
    public void unload() {
        if (loaded == null) {
            return;
        }
        Loaded old = loaded;
        loaded = null;
        try {
            old.module().disable();
        } catch (Throwable error) {
            plugin.report("모듈 끄기", error);
        } finally {
            old.scope().close();
            release(old.classes(), old.copy());
        }
    }

    private void release(URLClassLoader classes, Path copy) {
        try {
            classes.close();
            Files.deleteIfExists(copy);
        } catch (IOException e) {
            plugin.getLogger().warning("임시 파일 정리 실패 (다음 시작 때 지웁니다): " + e.getMessage());
        }
    }
}
