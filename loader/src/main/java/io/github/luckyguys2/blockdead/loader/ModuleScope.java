package io.github.luckyguys2.blockdead.loader;

import io.github.luckyguys2.blockdead.api.ModuleContext;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** 모듈 한 번의 수명 동안 만든 것을 기억했다가 한꺼번에 치운다. */
final class ModuleScope implements ModuleContext {

    private final BlockDeadPlugin plugin;
    private final List<Listener> listeners = new ArrayList<>();
    private final Set<BukkitTask> tasks = new HashSet<>();
    private final List<Entity> entities = new ArrayList<>();
    private final Deque<Runnable> undos = new ArrayDeque<>();
    private boolean closed;

    ModuleScope(BlockDeadPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public Plugin plugin() {
        return plugin;
    }

    @Override
    public Path dataFolder() {
        return plugin.getDataFolder().toPath();
    }

    @Override
    public void listen(Listener listener) {
        ensureOpen();
        Bukkit.getPluginManager().registerEvents(listener, plugin);
        listeners.add(listener);
    }

    @Override
    public BukkitTask runLater(Runnable task, long delayTicks) {
        ensureOpen();
        BukkitTask[] holder = new BukkitTask[1];
        holder[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            tasks.remove(holder[0]);
            guard(task);
        }, delayTicks);
        tasks.add(holder[0]);
        return holder[0];
    }

    @Override
    public BukkitTask runTimer(Runnable task, long delayTicks, long periodTicks) {
        ensureOpen();
        BukkitTask created = Bukkit.getScheduler()
                .runTaskTimer(plugin, () -> guard(task), delayTicks, periodTicks);
        tasks.add(created);
        return created;
    }

    @Override
    public <T extends Entity> T track(T entity) {
        ensureOpen();
        // 서버가 갑자기 꺼져도 월드에 저장되지 않게 한다.
        entity.setPersistent(false);
        entities.removeIf(old -> old.isDead());
        entities.add(entity);
        return entity;
    }

    @Override
    public void onClose(Runnable undo) {
        ensureOpen();
        undos.push(undo);
    }

    @Override
    public void report(String where, Throwable error) {
        plugin.report(where, error);
    }

    @Override
    public void event(String line) {
        plugin.errors().event(line);
    }

    @Override
    public void debug(String line) {
        plugin.debug(line);
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        listeners.forEach(HandlerList::unregisterAll);
        listeners.clear();
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        while (!undos.isEmpty()) {
            guard(undos.pop());
        }
        for (Entity entity : entities) {
            guard(entity::remove);
        }
        entities.clear();
    }

    private void guard(Runnable task) {
        try {
            task.run();
        } catch (Throwable error) {
            plugin.report("예약 작업", error);
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("이미 내려간 모듈입니다.");
        }
    }
}
