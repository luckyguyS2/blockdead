package io.github.luckyguys2.blockdead.loader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 게임 모듈 파일의 교체와 되돌리기. 서버 API 에 의존하지 않는다. */
final class ModuleFiles {

    /** 모듈을 켜고 끄는 쪽. */
    interface Host {
        void load(Path jar) throws Exception;

        void unload();
    }

    /** 새 버전이 켜지지 않았을 때. restored 는 이전 버전이 다시 켜졌는지. */
    static final class InstallFailed extends Exception {
        final boolean restored;

        InstallFailed(Throwable cause, boolean restored) {
            super(cause);
            this.restored = restored;
        }
    }

    private final Path modules;

    ModuleFiles(Path dataFolder) {
        this.modules = dataFolder.resolve("modules");
    }

    Path current() {
        return modules.resolve("current.jar");
    }

    Path previous() {
        return modules.resolve("previous.jar");
    }

    Path temp(String name) throws IOException {
        Files.createDirectories(modules);
        return modules.resolve(name);
    }

    /**
     * 실행용 복사본을 만든다. Windows 는 열려 있는 jar 를 덮어쓸 수 없으므로
     * current.jar 를 직접 열지 않는다.
     */
    Path runningCopy(Path jar) throws IOException {
        Path running = modules.resolve("running");
        Files.createDirectories(running);
        Path copy = Files.createTempFile(running, "game-", ".jar");
        Files.copy(jar, copy, StandardCopyOption.REPLACE_EXISTING);
        return copy;
    }

    /** 지난 실행에서 남은 복사본을 지운다. */
    void cleanRunning() {
        Path running = modules.resolve("running");
        if (!Files.isDirectory(running)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(running, "*.jar")) {
            for (Path file : files) {
                try {
                    Files.delete(file);
                } catch (IOException ignored) {
                    // 아직 열려 있으면 다음 시작 때 지운다.
                }
            }
        } catch (IOException ignored) {
            // 청소는 실패해도 동작에 지장이 없다.
        }
    }

    boolean isCurrent(Path candidate) throws IOException {
        return Files.exists(current()) && sha256(candidate).equals(sha256(current()));
    }

    /** candidate 를 설치한다. 켜지지 않으면 쓰던 버전으로 되돌린다. */
    void install(Path candidate, Host host) throws IOException, InstallFailed {
        Files.createDirectories(modules);
        boolean had = Files.exists(current());
        Path backup = modules.resolve("backup.jar");
        if (had) {
            copy(current(), backup);
        }
        host.unload();
        try {
            copy(candidate, current());
            host.load(current());
        } catch (Throwable failure) {
            boolean restored = false;
            if (had) {
                copy(backup, current());
                try {
                    host.load(current());
                    restored = true;
                } catch (Throwable second) {
                    failure.addSuppressed(second);
                }
                Files.deleteIfExists(backup);
            } else {
                Files.deleteIfExists(current());
            }
            throw new InstallFailed(failure, restored);
        }
        if (had) {
            Files.move(backup, previous(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
    }
}
