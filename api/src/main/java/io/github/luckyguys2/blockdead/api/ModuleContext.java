package io.github.luckyguys2.blockdead.api;

import java.nio.file.Path;
import org.bukkit.entity.Entity;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * 게임 모듈이 서버에 무언가를 만들 때 거치는 창구.
 * 여기를 거친 것은 모듈이 내려갈 때 자동으로 정리된다.
 */
public interface ModuleContext {

    Plugin plugin();

    /** plugins/BlockDead 폴더. */
    Path dataFolder();

    void listen(Listener listener);

    BukkitTask runLater(Runnable task, long delayTicks);

    BukkitTask runTimer(Runnable task, long delayTicks, long periodTicks);

    /** 모듈이 소환한 엔티티를 등록한다. 모듈이 내려가면 제거된다. */
    <T extends Entity> T track(T entity);

    /** 바꾼 블록이나 능력치처럼 되돌려야 하는 것을 등록한다. 늦게 등록한 것부터 실행된다. */
    void onClose(Runnable undo);

    /** 직접 잡은 예외를 오류 로그에 남긴다. */
    void report(String where, Throwable error);

    /** 오류 보고서의 '직전 게임 기록'에 한 줄 남긴다. */
    void event(String line);

    /** /bd debug on 일 때만 남는 상세 기록. */
    void debug(String line);
}
