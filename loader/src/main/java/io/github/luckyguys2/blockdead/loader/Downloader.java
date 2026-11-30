package io.github.luckyguys2.blockdead.loader;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Pattern;

/** GitHub Releases 의 최신 게임 모듈을 받는다. 메인 스레드에서 부르면 안 된다. */
final class Downloader {

    private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+");
    private static final String ASSET = "blockdead-game.jar";

    private Downloader() {}

    static void downloadLatest(String repository, Path target) throws IOException, InterruptedException {
        if (repository == null || !REPOSITORY.matcher(repository).matches()) {
            throw new IOException("config.yml 의 repository 는 '아이디/저장소' 형식이어야 합니다.");
        }
        String base = "https://github.com/" + repository + "/releases/latest/download/";
        // 지난번에 남은 파일 위에 덮어쓰면 뒤쪽 내용이 남을 수 있다.
        Files.deleteIfExists(target);
        try (HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15))
                .build()) {
            HttpResponse<String> checksum = client.send(
                    request(base + ASSET + ".sha256"), HttpResponse.BodyHandlers.ofString());
            check(checksum.statusCode());
            String expected = checksum.body().strip().split("\\s+")[0];

            HttpResponse<Path> jar = client.send(
                    request(base + ASSET), HttpResponse.BodyHandlers.ofFile(target));
            if (jar.statusCode() != 200) {
                Files.deleteIfExists(target);
                check(jar.statusCode());
            }
            if (!ModuleFiles.sha256(target).equalsIgnoreCase(expected)) {
                Files.deleteIfExists(target);
                throw new IOException("받은 파일의 해시가 다릅니다. 잠시 뒤 다시 시도하세요.");
            }
        }
    }

    private static HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "BlockDead-Loader")
                .build();
    }

    private static void check(int status) throws IOException {
        if (status == 404) {
            throw new IOException("게시된 버전이 없습니다. GitHub 의 Releases 와 공개 설정을 확인하세요.");
        }
        if (status != 200) {
            throw new IOException("내려받기 실패 (HTTP " + status + ")");
        }
    }
}
