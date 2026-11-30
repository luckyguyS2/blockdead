package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.ModuleContext;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

/** 경기 한 판. 우클릭을 누르고 있으면 클라이언트가 4틱마다 우클릭을 다시 보내는 점을 이용해 '유지'를 판정한다. */
final class Match {

    private static final int HOLD_TICKS = 8;
    private static final float WALK = 0.2f;
    private static final double DT = 0.05;

    enum State {
        HEALTHY("건강"), INJURED("부상"), DYING("빈사"), CARRIED("업힘"),
        HOOKED("갈고리"), DEAD("사망"), ESCAPED("탈출");

        final String label;

        State(String label) {
            this.label = label;
        }

        boolean standing() {
            return this == HEALTHY || this == INJURED;
        }

        boolean alive() {
            return this != DEAD && this != ESCAPED;
        }
    }

    static final class Survivor {
        final UUID id;
        final String name;
        State state = State.HEALTHY;
        int hookStage;
        int hook = -1;
        int wiggles;
        double stageLeft;
        double bleedLeft;
        double heal;
        double rescue;

        Survivor(UUID id, String name, double bleed) {
            this.id = id;
            this.name = name;
            this.bleedLeft = bleed;
        }
    }

    static final class Spot {
        final Location block;
        double progress;
        boolean done;
        boolean regressing;
        TextDisplay label;

        Spot(Location block) {
            this.block = block;
        }

        Location center() {
            return block.clone().add(0.5, 0.5, 0.5);
        }
    }

    private record Hold(String key, int tick) {}

    private final ModuleContext ctx;
    private final Settings s;
    private final Arena arena;
    private final World world;
    private final UUID killer;
    private final String killerName;
    private final Runnable onFinish;
    private final NamespacedKey cameraKey;
    private final NamespacedKey jumpKey;
    private final Map<UUID, Survivor> survivors = new LinkedHashMap<>();
    private final Map<UUID, PlayerSnapshot> snapshots = new LinkedHashMap<>();
    private final Map<UUID, Hold> holds = new HashMap<>();
    private final List<Spot> gens = new ArrayList<>();
    private final List<Spot> gates = new ArrayList<>();
    private final List<Location> hooks = new ArrayList<>();
    private final int required;

    private BukkitTask ticker;
    private boolean powered;
    private boolean releasing;
    private boolean ended;
    private int doneCount;
    private int startTick;
    private int killerReady;
    private int kickTicks;
    private String kickKey;
    private UUID carried;
    private double collapseLeft = -1;

    Match(ModuleContext ctx, Settings settings, Arena arena, List<Player> survivorPlayers,
            Player killerPlayer, Runnable onFinish) {
        this.ctx = ctx;
        this.s = settings;
        this.arena = arena;
        this.world = arena.world();
        this.onFinish = onFinish;
        this.killer = killerPlayer == null ? null : killerPlayer.getUniqueId();
        this.killerName = killerPlayer == null ? "없음" : killerPlayer.getName();
        this.cameraKey = new NamespacedKey(ctx.plugin(), "camera");
        this.jumpKey = new NamespacedKey(ctx.plugin(), "hook_jump");
        for (Player p : survivorPlayers) {
            survivors.put(p.getUniqueId(), new Survivor(p.getUniqueId(), p.getName(), s.bleedSeconds()));
        }
        int n = survivors.size();
        List<Location> spots = new ArrayList<>(arena.locations(Arena.Kind.GENERATOR));
        Collections.shuffle(spots);
        int spawned = Math.min(spots.size(), n + s.extraSpawned());
        this.required = Math.max(1, Math.min(spawned, n + s.extraRequired()));
        spots.subList(0, spawned).forEach(l -> gens.add(new Spot(l)));
        arena.locations(Arena.Kind.GATE).forEach(l -> gates.add(new Spot(l)));
        hooks.addAll(arena.locations(Arena.Kind.HOOK));
    }

    /** 필요한 발전기 수. 시작 전에 맵의 발전기 수와 비교하는 데 쓴다. */
    static int requiredFor(Settings s, int survivors) {
        return survivors + s.extraRequired();
    }

    // ------------------------------------------------------------------ 시작과 끝

    void begin() {
        startTick = now();
        List<Location> survivorSpawns = arena.locations(Arena.Kind.SURVIVOR);
        List<Location> killerSpawns = arena.locations(Arena.Kind.KILLER);
        int i = 0;
        for (Survivor v : survivors.values()) {
            Player p = Bukkit.getPlayer(v.id);
            prepare(p, survivorSpawns.get(i++ % survivorSpawns.size()), !s.survivorThirdPerson());
            p.showTitle(Title.title(text("생존자", NamedTextColor.GREEN),
                    text("발전기 " + required + "개를 고치고 탈출하세요", NamedTextColor.GRAY)));
        }
        Player k = killerPlayer();
        if (k != null) {
            prepare(k, killerSpawns.get(ThreadLocalRandom.current().nextInt(killerSpawns.size())), true);
            k.setWalkSpeed(killerWalk());
            k.showTitle(Title.title(text("살인마", NamedTextColor.RED),
                    text("생존자를 쓰러뜨려 갈고리에 거세요", NamedTextColor.GRAY)));
        }
        for (Spot g : gens) {
            g.label = label(g.block);
        }
        for (Spot g : gates) {
            g.label = label(g.block);
        }
        updateLabels();
        ticker = ctx.runTimer(this::tick, 1L, 1L);
        broadcast(text("경기 시작! 살인마: " + killerName + " / 발전기 " + gens.size() + "개 중 "
                + required + "개 수리", NamedTextColor.GOLD));
        ctx.event("경기 시작: 맵 " + arena.name + ", 살인마 " + killerName + ", 생존자 " + survivors.size());
    }

    private void prepare(Player p, Location at, boolean firstPerson) {
        snapshots.put(p.getUniqueId(), PlayerSnapshot.take(p));
        p.leaveVehicle();
        p.eject();
        p.getInventory().clear();
        p.setGameMode(GameMode.ADVENTURE);
        p.setFoodLevel(20);
        p.setSaturation(20);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setWalkSpeed(WALK);
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.teleport(at);
        if (firstPerson) {
            addModifier(p, "camera_distance", cameraKey, -64);
        }
    }

    /** 경기를 끝내고 모두 원래대로 돌려놓는다. 여러 번 불러도 된다. */
    void stop(String reason) {
        if (ended) {
            return;
        }
        ended = true;
        if (ticker != null) {
            ticker.cancel();
        }
        int escaped = 0;
        int dead = 0;
        StringBuilder detail = new StringBuilder();
        for (Survivor v : survivors.values()) {
            if (v.state == State.ESCAPED) {
                escaped++;
            } else if (v.state == State.DEAD) {
                dead++;
            }
            detail.append(v.name).append(' ').append(v.state.alive() ? "생존(중단)" : v.state.label).append("  ");
        }
        int seconds = (now() - startTick) / 20;
        Component result = text("경기 종료: " + reason, NamedTextColor.GOLD)
                .append(Component.newline())
                .append(text("탈출 " + escaped + "명, 사망 " + dead + "명, " + (seconds / 60) + "분 "
                        + (seconds % 60) + "초", NamedTextColor.WHITE))
                .append(Component.newline())
                .append(text(detail.toString().trim(), NamedTextColor.GRAY));
        for (UUID id : new ArrayList<>(snapshots.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                restore(p);
                p.sendMessage(result);
            }
        }
        snapshots.clear();
        for (Spot spot : gens) {
            removeLabel(spot);
        }
        for (Spot spot : gates) {
            removeLabel(spot);
        }
        ctx.event("경기 종료: " + reason + " (탈출 " + escaped + ", 사망 " + dead + ")");
        onFinish.run();
    }

    private void restore(Player p) {
        releasing = true;
        try {
            if (p.isInsideVehicle()) {
                p.leaveVehicle();
            }
            p.eject();
        } finally {
            releasing = false;
        }
        clearEffects(p);
        removeModifier(p, "camera_distance", cameraKey);
        PlayerSnapshot snapshot = snapshots.remove(p.getUniqueId());
        if (snapshot != null) {
            snapshot.restore(p, arena.location(Arena.Kind.LOBBY));
        }
    }

    /** 서버가 경기 중에 꺼졌을 때 남은 효과를 지운다. 접속할 때 부른다. */
    static void cleanLeftovers(Player p, org.bukkit.plugin.Plugin plugin) {
        removeModifier(p, "camera_distance", new NamespacedKey(plugin, "camera"));
        removeModifier(p, "jump_strength", new NamespacedKey(plugin, "hook_jump"));
        p.setPose(Pose.STANDING, false);
    }

    boolean involves(UUID id) {
        return snapshots.containsKey(id);
    }

    // ------------------------------------------------------------------ 매 틱

    private void tick() {
        if (ended) {
            return;
        }
        int now = now();
        tickGenerators();
        tickKiller(now);
        for (Survivor v : survivors.values()) {
            tickSurvivor(v);
        }
        tickGates();
        if (collapseLeft >= 0) {
            collapseLeft -= DT;
            if (collapseLeft <= 0) {
                collapseLeft = 0;
                for (Survivor v : survivors.values()) {
                    if (v.state.alive()) {
                        die(v, "탈출구 붕괴");
                    }
                }
            }
        }
        if (now % 10 == 0) {
            updateLabels();
            hud();
        }
        if (survivors.values().stream().noneMatch(v -> v.state.alive())) {
            long escaped = survivors.values().stream().filter(v -> v.state == State.ESCAPED).count();
            stop(escaped * 2 >= survivors.size() ? "생존자 승리" : "살인마 승리");
        }
    }

    private void tickGenerators() {
        for (int i = 0; i < gens.size(); i++) {
            Spot g = gens.get(i);
            if (g.done) {
                continue;
            }
            int n = holders("gen:" + i, null).size();
            if (n > 0) {
                g.regressing = false;
                g.progress += rate(n) * DT;
                if (g.progress >= s.repairSeconds()) {
                    completeGenerator(g);
                }
            } else if (g.regressing) {
                g.progress -= s.regression() * DT;
                if (g.progress <= 0) {
                    g.progress = 0;
                    g.regressing = false;
                }
            }
        }
    }

    private void tickKiller(int now) {
        String key = killer == null ? null : active(holds.get(killer), now);
        if (key != null && key.startsWith("gen:") && carried == null) {
            Spot g = gens.get(Integer.parseInt(key.substring(4)));
            if (!g.done && g.progress > 0 && !g.regressing && !powered) {
                if (!key.equals(kickKey)) {
                    kickKey = key;
                    kickTicks = 0;
                }
                if (++kickTicks >= Math.round(s.kickSeconds() * 20)) {
                    g.progress = Math.max(0, g.progress - s.repairSeconds() * s.kickPercent() / 100);
                    g.regressing = g.progress > 0;
                    kickKey = null;
                    sound(g.center(), Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 1f, 0.8f);
                    ctx.event("발전기 부숨");
                }
                return;
            }
        }
        kickKey = null;
        kickTicks = 0;
    }

    private void tickSurvivor(Survivor v) {
        Player p = Bukkit.getPlayer(v.id);
        if (p == null) {
            return;
        }
        switch (v.state) {
            case INJURED -> {
                int n = helpers(v, p).size();
                if (n > 0) {
                    v.heal += rate(n) * DT;
                    if (v.heal >= s.healSeconds()) {
                        v.heal = 0;
                        v.state = State.HEALTHY;
                        p.sendActionBar(text("치료 완료", NamedTextColor.GREEN));
                    }
                }
            }
            case DYING -> {
                int n = helpers(v, p).size();
                if (n > 0) {
                    v.heal += rate(n) * DT;
                    if (v.heal >= s.healSeconds()) {
                        v.heal = 0;
                        v.state = State.INJURED;
                        p.setPose(Pose.STANDING, false);
                        p.setWalkSpeed(WALK);
                        broadcast(text(v.name + " 님이 일어났습니다", NamedTextColor.GREEN));
                    }
                } else {
                    v.bleedLeft -= DT;
                    if (v.bleedLeft <= 0) {
                        die(v, "출혈");
                    }
                }
            }
            case HOOKED -> tickHooked(v, p);
            default -> {
            }
        }
    }

    private void tickHooked(Survivor v, Player p) {
        Location spot = hookSpot(v.hook);
        if (p.getLocation().distanceSquared(spot) > 0.09) {
            spot.setYaw(p.getLocation().getYaw());
            spot.setPitch(p.getLocation().getPitch());
            p.teleport(spot);
        }
        Set<Player> rescuers = new LinkedHashSet<>(holders("player:" + v.id, v.id));
        rescuers.addAll(holders("hook:" + v.hook, v.id));
        if (!rescuers.isEmpty()) {
            v.rescue += DT;
            if (v.rescue >= s.rescueSeconds()) {
                v.rescue = 0;
                v.state = State.INJURED;
                v.heal = 0;
                v.hook = -1;
                removeModifier(p, "jump_strength", jumpKey);
                p.setWalkSpeed(WALK);
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 1, false, false));
                broadcast(text(rescuers.iterator().next().getName() + " 님이 " + v.name
                        + " 님을 구출했습니다", NamedTextColor.GREEN));
                ctx.event("구출: " + v.name);
            }
            return;
        }
        v.rescue = 0;
        v.stageLeft -= DT;
        if (v.stageLeft <= 0) {
            if (v.hookStage == 1) {
                v.hookStage = 2;
                v.stageLeft = s.hookPhase();
                p.sendMessage(text("갈고리 2단계에 들어갔습니다. 다음에 걸리면 처형됩니다.", NamedTextColor.RED));
            } else {
                die(v, "처형");
            }
        }
    }

    private void tickGates() {
        if (!powered) {
            return;
        }
        boolean anyOpen = false;
        for (int i = 0; i < gates.size(); i++) {
            Spot gate = gates.get(i);
            if (gate.done) {
                anyOpen = true;
                continue;
            }
            if (!holders("gate:" + i, null).isEmpty()) {
                gate.progress += DT;
                if (gate.progress >= s.gateSeconds()) {
                    gate.done = true;
                    anyOpen = true;
                    sound(gate.center(), Sound.BLOCK_IRON_DOOR_OPEN, 2f, 0.6f);
                    broadcast(text("탈출구가 열렸습니다! " + (int) s.collapseSeconds()
                            + "초 안에 나가세요", NamedTextColor.GOLD));
                    if (collapseLeft < 0) {
                        collapseLeft = s.collapseSeconds();
                    }
                }
            }
        }
        if (!anyOpen) {
            return;
        }
        double radius = s.escapeRadius() * s.escapeRadius();
        for (Survivor v : survivors.values()) {
            Player p = Bukkit.getPlayer(v.id);
            if (p == null || !v.state.standing()) {
                continue;
            }
            for (Spot gate : gates) {
                if (gate.done && p.getWorld().equals(world)
                        && p.getLocation().distanceSquared(gate.center()) <= radius) {
                    v.state = State.ESCAPED;
                    clearEffects(p);
                    p.setGameMode(GameMode.SPECTATOR);
                    p.showTitle(Title.title(text("탈출 성공", NamedTextColor.GREEN), Component.empty()));
                    broadcast(text(v.name + " 님이 탈출했습니다", NamedTextColor.GREEN));
                    ctx.event("탈출: " + v.name);
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ 행동

    private void completeGenerator(Spot g) {
        g.progress = s.repairSeconds();
        g.done = true;
        doneCount++;
        sound(g.center(), Sound.BLOCK_BEACON_ACTIVATE, 3f, 1.2f);
        ctx.event("발전기 완료 " + doneCount + "/" + required);
        if (doneCount >= required && !powered) {
            powered = true;
            for (UUID id : snapshots.keySet()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 0.8f);
                    p.showTitle(Title.title(Component.empty(),
                            text("탈출구에 전원이 들어왔습니다", NamedTextColor.GOLD)));
                }
            }
        } else {
            broadcast(text("발전기 수리 완료 (" + doneCount + "/" + required + ")", NamedTextColor.YELLOW));
        }
    }

    private void hit(Player attacker, Player victim, Survivor v) {
        int now = now();
        if (now < killerReady || carried != null || !v.state.standing()) {
            return;
        }
        int cooldown = (int) Math.round(s.hitCooldown() * 20);
        killerReady = now + cooldown;
        attacker.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, cooldown, 2, false, false));
        victim.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 1, false, false));
        sound(victim.getLocation(), Sound.ENTITY_PLAYER_HURT, 1.5f, 0.8f);
        if (v.state == State.HEALTHY) {
            v.state = State.INJURED;
            v.heal = 0;
            ctx.event("공격: " + v.name + " 부상");
        } else {
            v.state = State.DYING;
            v.heal = 0;
            victim.removePotionEffect(PotionEffectType.SPEED);
            victim.setPose(Pose.SWIMMING, true);
            victim.setWalkSpeed(0.03f);
            broadcast(text(v.name + " 님이 쓰러졌습니다", NamedTextColor.RED));
            ctx.event("공격: " + v.name + " 빈사");
        }
    }

    private void pickUp(Player k, Player target, Survivor v) {
        if (carried != null || v.state != State.DYING) {
            return;
        }
        v.state = State.CARRIED;
        v.wiggles = 0;
        carried = v.id;
        target.setPose(Pose.STANDING, false);
        k.addPassenger(target);
        k.setWalkSpeed(WALK);
        target.sendMessage(text("업혔습니다. 웅크리기를 여러 번 눌러 몸부림치세요.", NamedTextColor.YELLOW));
        ctx.event("업기: " + v.name);
    }

    private void tryHook(Player k) {
        Player target = Bukkit.getPlayer(carried);
        Survivor v = survivors.get(carried);
        int best = -1;
        double bestDistance = 3.5 * 3.5;
        for (int i = 0; i < hooks.size(); i++) {
            Location center = hooks.get(i).clone().add(0.5, 0.5, 0.5);
            if (center.getWorld().equals(k.getWorld())) {
                double d = center.distanceSquared(k.getLocation());
                if (d <= bestDistance) {
                    bestDistance = d;
                    best = i;
                }
            }
        }
        if (best < 0 || target == null || v == null) {
            k.sendActionBar(text("갈고리 가까이에서 우클릭하세요", NamedTextColor.GRAY));
            return;
        }
        release();
        v.hookStage++;
        if (v.hookStage > 2) {
            die(v, "세 번째 갈고리");
            return;
        }
        v.state = State.HOOKED;
        v.hook = best;
        v.rescue = 0;
        v.stageLeft = s.hookPhase();
        Location spot = hookSpot(best);
        spot.setYaw(target.getLocation().getYaw());
        target.teleport(spot);
        target.setWalkSpeed(0f);
        addModifier(target, "jump_strength", jumpKey, -10);
        sound(spot, Sound.ENTITY_IRON_GOLEM_DAMAGE, 1.5f, 0.5f);
        broadcast(text(v.name + " 님이 갈고리에 걸렸습니다 (" + v.hookStage + "단계)", NamedTextColor.RED));
        ctx.event("갈고리: " + v.name + " " + v.hookStage + "단계");
    }

    /** 업고 있던 생존자를 내려놓는다. 상태는 부르는 쪽이 정한다. */
    private void release() {
        Player k = killerPlayer();
        Player c = carried == null ? null : Bukkit.getPlayer(carried);
        releasing = true;
        try {
            if (k != null && c != null) {
                k.removePassenger(c);
            } else if (c != null) {
                c.leaveVehicle();
            }
        } finally {
            releasing = false;
        }
        carried = null;
        if (k != null) {
            k.setWalkSpeed(killerWalk());
        }
    }

    private void die(Survivor v, String reason) {
        if (v.id.equals(carried)) {
            release();
        }
        v.state = State.DEAD;
        Player p = Bukkit.getPlayer(v.id);
        if (p != null) {
            clearEffects(p);
            p.setGameMode(GameMode.SPECTATOR);
            p.showTitle(Title.title(text("사망", NamedTextColor.DARK_RED), text(reason, NamedTextColor.GRAY)));
            sound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.2f);
        }
        broadcast(text(v.name + " 님이 사망했습니다 (" + reason + ")", NamedTextColor.DARK_RED));
        ctx.event("사망: " + v.name + " " + reason);
    }

    // ------------------------------------------------------------------ 이벤트 (BlockDeadGame 이 넘겨준다)

    void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !involves(victim.getUniqueId())) {
            return;
        }
        event.setCancelled(true);
        if (event instanceof EntityDamageByEntityEvent byEntity
                && byEntity.getDamager() instanceof Player attacker
                && attacker.getUniqueId().equals(killer)) {
            Survivor v = survivors.get(victim.getUniqueId());
            if (v != null) {
                hit(attacker, victim, v);
            }
        }
    }

    void onInteractBlock(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player p = event.getPlayer();
        Block block = event.getClickedBlock();
        if (block == null || !involves(p.getUniqueId())) {
            return;
        }
        if (p.getUniqueId().equals(killer) && carried != null) {
            event.setCancelled(true);
            tryHook(p);
            return;
        }
        String key = spotKey(block);
        if (key != null) {
            event.setCancelled(true);
            holds.put(p.getUniqueId(), new Hold(key, now()));
        }
    }

    void onInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !(event.getRightClicked() instanceof Player target)) {
            return;
        }
        Player p = event.getPlayer();
        Survivor v = survivors.get(target.getUniqueId());
        if (v == null || !involves(p.getUniqueId())) {
            return;
        }
        event.setCancelled(true);
        if (p.getUniqueId().equals(killer)) {
            pickUp(p, target, v);
        } else {
            holds.put(p.getUniqueId(), new Hold("player:" + v.id, now()));
        }
    }

    void onSneak(Player p) {
        Survivor v = survivors.get(p.getUniqueId());
        if (v == null || v.state != State.CARRIED) {
            return;
        }
        v.wiggles++;
        p.sendActionBar(text("몸부림 " + v.wiggles + "/" + s.wigglePresses(), NamedTextColor.YELLOW));
        if (v.wiggles >= s.wigglePresses()) {
            release();
            v.state = State.INJURED;
            p.setWalkSpeed(WALK);
            Player k = killerPlayer();
            if (k != null) {
                k.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 3, false, false));
            }
            broadcast(text(v.name + " 님이 몸부림쳐 빠져나왔습니다", NamedTextColor.GREEN));
            ctx.event("몸부림 탈출: " + v.name);
        }
    }

    void onDismount(EntityDismountEvent event) {
        if (!releasing && event.getEntity() instanceof Player p && p.getUniqueId().equals(carried)) {
            event.setCancelled(true);
        }
    }

    void onQuit(Player p) {
        UUID id = p.getUniqueId();
        if (!involves(id)) {
            return;
        }
        if (id.equals(killer)) {
            stop("살인마가 나갔습니다");
            return;
        }
        Survivor v = survivors.get(id);
        if (v != null && v.state.alive()) {
            if (id.equals(carried)) {
                release();
            }
            v.state = State.DEAD;
            broadcast(text(v.name + " 님이 나갔습니다", NamedTextColor.GRAY));
        }
        restore(p);
    }

    // ------------------------------------------------------------------ 표시

    private void hud() {
        int left = Math.max(0, required - doneCount);
        String gensText = powered ? "탈출구를 여세요" : "발전기 " + left + "개 남음";
        String collapse = collapseLeft >= 0 ? " | 붕괴 " + (int) Math.ceil(collapseLeft) + "초" : "";
        long alive = survivors.values().stream().filter(v -> v.state.alive()).count();
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            Survivor v = survivors.get(id);
            String line;
            if (id.equals(killer)) {
                line = gensText + " | 남은 생존자 " + alive + "명" + (carried != null ? " | 갈고리로 가세요" : "");
            } else if (v == null || !v.state.alive()) {
                line = gensText + collapse;
            } else {
                line = gensText + " | " + v.state.label + stateDetail(v) + collapse;
            }
            p.sendActionBar(text(line, NamedTextColor.WHITE));
        }
    }

    private String stateDetail(Survivor v) {
        return switch (v.state) {
            case INJURED -> v.heal > 0 ? " (치료 " + percent(v.heal, s.healSeconds()) + ")" : "";
            case DYING -> " (출혈 " + (int) v.bleedLeft + "초"
                    + (v.heal > 0 ? ", 회복 " + percent(v.heal, s.healSeconds()) : "") + ")";
            case HOOKED -> " " + v.hookStage + "단계 (" + (int) Math.ceil(v.stageLeft) + "초)";
            default -> "";
        };
    }

    private void updateLabels() {
        for (Spot g : gens) {
            if (g.label == null) {
                continue;
            }
            if (g.done) {
                g.label.text(text("발전기 완료", NamedTextColor.GREEN));
            } else if (powered) {
                g.label.text(text("발전기", NamedTextColor.DARK_GRAY));
            } else {
                g.label.text(text("발전기 " + percent(g.progress, s.repairSeconds())
                        + (g.regressing ? " (감소 중)" : ""), g.regressing ? NamedTextColor.RED : NamedTextColor.YELLOW));
            }
        }
        for (Spot g : gates) {
            if (g.label == null) {
                continue;
            }
            if (g.done) {
                g.label.text(text("탈출구 열림", NamedTextColor.GREEN));
            } else if (!powered) {
                g.label.text(text("탈출구 (전원 꺼짐)", NamedTextColor.DARK_GRAY));
            } else {
                g.label.text(text("탈출구 " + percent(g.progress, s.gateSeconds()), NamedTextColor.GOLD));
            }
        }
    }

    private TextDisplay label(Location block) {
        Location at = block.clone().add(0.5, 1.6, 0.5);
        return ctx.track(world.spawn(at, TextDisplay.class, d -> {
            d.setBillboard(Display.Billboard.CENTER);
            d.text(Component.empty());
        }));
    }

    private static void removeLabel(Spot spot) {
        if (spot.label != null) {
            spot.label.remove();
            spot.label = null;
        }
    }

    private void broadcast(Component message) {
        Component line = text("[BD] ", NamedTextColor.DARK_RED).append(message);
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendMessage(line);
            }
        }
    }

    private void sound(Location at, Sound sound, float volume, float pitch) {
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getWorld().equals(at.getWorld())) {
                p.playSound(at, sound, volume, pitch);
            }
        }
    }

    // ------------------------------------------------------------------ 도우미

    private String spotKey(Block block) {
        for (int i = 0; i < gens.size(); i++) {
            if (sameBlock(gens.get(i).block, block)) {
                return "gen:" + i;
            }
        }
        for (int i = 0; i < gates.size(); i++) {
            if (sameBlock(gates.get(i).block, block)) {
                return "gate:" + i;
            }
        }
        for (int i = 0; i < hooks.size(); i++) {
            if (sameBlock(hooks.get(i), block)) {
                return "hook:" + i;
            }
        }
        return null;
    }

    private static boolean sameBlock(Location at, Block block) {
        return at.getBlockX() == block.getX() && at.getBlockY() == block.getY()
                && at.getBlockZ() == block.getZ() && block.getWorld().equals(at.getWorld());
    }

    /** key 를 지금 우클릭으로 유지 중인 서 있는 생존자들. */
    private List<Player> holders(String key, UUID except) {
        int now = now();
        List<Player> list = new ArrayList<>();
        for (Survivor v : survivors.values()) {
            if (!v.state.standing() || v.id.equals(except) || !key.equals(active(holds.get(v.id), now))) {
                continue;
            }
            Player p = Bukkit.getPlayer(v.id);
            if (p != null) {
                list.add(p);
            }
        }
        return list;
    }

    private List<Player> helpers(Survivor v, Player target) {
        List<Player> list = holders("player:" + v.id, v.id);
        list.removeIf(p -> !p.getWorld().equals(target.getWorld())
                || p.getLocation().distanceSquared(target.getLocation()) > 9);
        return list;
    }

    private static String active(Hold hold, int now) {
        return hold != null && now - hold.tick() <= HOLD_TICKS ? hold.key() : null;
    }

    /** 여러 명이 함께하면 1명당 15%씩 느려진다. */
    private static double rate(int people) {
        return people * Math.max(0.1, 1 - 0.15 * (people - 1));
    }

    private Location hookSpot(int index) {
        return hooks.get(index).clone().add(0.5, 1, 0.5);
    }

    private Player killerPlayer() {
        return killer == null ? null : Bukkit.getPlayer(killer);
    }

    private float killerWalk() {
        return (float) Math.min(1.0, WALK * s.killerSpeed());
    }

    private void clearEffects(Player p) {
        p.setPose(Pose.STANDING, false);
        p.setWalkSpeed(WALK);
        removeModifier(p, "jump_strength", jumpKey);
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
    }

    private static int now() {
        return Bukkit.getCurrentTick();
    }

    private static String percent(double value, double max) {
        return (int) Math.min(100, value * 100 / max) + "%";
    }

    private static Component text(String content, TextColor color) {
        return Component.text(content, color);
    }

    private static Attribute attribute(String key) {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.ATTRIBUTE).get(NamespacedKey.minecraft(key));
    }

    private static void addModifier(Player p, String attributeKey, NamespacedKey key, double amount) {
        Attribute attribute = attribute(attributeKey);
        AttributeInstance instance = attribute == null ? null : p.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        removeModifier(instance, key);
        instance.addModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.ADD_NUMBER,
                EquipmentSlotGroup.ANY));
    }

    private static void removeModifier(Player p, String attributeKey, NamespacedKey key) {
        Attribute attribute = attribute(attributeKey);
        AttributeInstance instance = attribute == null ? null : p.getAttribute(attribute);
        if (instance != null) {
            removeModifier(instance, key);
        }
    }

    private static void removeModifier(AttributeInstance instance, NamespacedKey key) {
        for (AttributeModifier modifier : new ArrayList<>(instance.getModifiers())) {
            if (modifier.getKey().equals(key)) {
                instance.removeModifier(modifier);
            }
        }
    }
}
