package io.github.luckyguys2.blockdead.game;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/**
 * 반복 배경음악. 마인크래프트 소리는 재생 중에 크기를 못 바꾸므로, 곡 길이마다 다시 틀고
 * 곡이 바뀌면 이전 곡을 멈춘다. 공포 반경 세 곡은 길이가 같아 바꿔 끼워도 박자가 이어진다.
 * 소리 설정의 '주크박스/소리 블록' 크기로 조절된다.
 */
final class Music {

    static final SoundCategory CATEGORY = SoundCategory.RECORDS;

    /** 곡 이름 → 길이(틱). tools/make_music.py 와 맞춘다. */
    private static final Map<String, Integer> LENGTH = Map.of(
            "music.tr1", 96,
            "music.tr2", 96,
            "music.tr3", 96,
            "music.chase", 128,
            "music.lobby", 640);

    private record Playing(String track, int next) {}

    private static final Map<UUID, Playing> PLAYING = new HashMap<>();
    /** /bd music 로 듣고 있는 곡. 그동안 게임 음악은 끼어들지 않는다. */
    private static final Map<UUID, String> PREVIEW = new HashMap<>();

    private Music() {}

    /**
     * 매 틱 불러도 된다. 같은 곡이면 끝날 때만 다시 튼다.
     * 다른 곡이면 now 가 true 일 때 바로, 아니면 지금 곡이 끝난 뒤 바꾼다 (멀어질 때 갑자기 끊기지 않게).
     */
    static void play(Player p, String track, float volume, boolean now) {
        String preview = PREVIEW.get(p.getUniqueId());
        if (preview != null && !preview.equals(track)) {
            return;
        }
        int tick = Bukkit.getCurrentTick();
        Playing current = PLAYING.get(p.getUniqueId());
        if (current != null && tick < current.next() && (current.track().equals(track) || !now)) {
            return;
        }
        if (current != null && !current.track().equals(track)) {
            p.stopSound("blockdead:" + current.track(), CATEGORY);
        }
        // 마인크래프트 기본 배경음이 겹치지 않게 끈다.
        p.stopSound(SoundCategory.MUSIC);
        int length = LENGTH.getOrDefault(track, 100);
        p.playSound(p, "blockdead:" + track, CATEGORY, volume, 1f);
        PLAYING.put(p.getUniqueId(), new Playing(track, tick + length));
    }

    static void stop(Player p) {
        Playing current = PLAYING.remove(p.getUniqueId());
        if (current != null) {
            p.stopSound("blockdead:" + current.track(), CATEGORY);
        }
    }

    static String current(Player p) {
        Playing current = PLAYING.get(p.getUniqueId());
        return current == null ? null : current.track();
    }

    /** 한 번 울리는 소리 (추격 시작 등). */
    static void sting(Player p, String sound, float volume) {
        p.playSound(p, "blockdead:" + sound, CATEGORY, volume, 1f);
    }

    static void forget(UUID id) {
        PLAYING.remove(id);
        PREVIEW.remove(id);
    }

    static void preview(Player p, String track) {
        PREVIEW.put(p.getUniqueId(), track);
        play(p, track, 1f, true);
    }

    static void endPreview(Player p) {
        if (PREVIEW.remove(p.getUniqueId()) != null) {
            stop(p);
        }
    }

    /** 미리듣기 곡이 끝나면 다시 튼다. 2틱마다. */
    static void tickPreviews() {
        PREVIEW.entrySet().removeIf(e -> Bukkit.getPlayer(e.getKey()) == null);
        PREVIEW.forEach((id, track) -> play(Bukkit.getPlayer(id), track, 1f, true));
    }
}
