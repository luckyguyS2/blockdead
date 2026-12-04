package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.ModuleContext;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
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
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;

/**
 * 경기 한 판. 우클릭을 누르고 있으면 클라이언트가 4틱마다 우클릭을 다시 보내는 점을 이용해 '유지'를 판정한다.
 * 스페이스는 PlayerInputEvent 로 받는다: 스킬 체크, 판자 내리기, 넘기.
 */
final class Match {

    private static final int HOLD_TICKS = 8;
    private static final float WALK = 0.2f;
    private static final double DT = 0.05;
    /** 스킬 체크 원의 칸 수. 바늘은 1틱에 한 칸 돈다. */
    private static final int CELLS = 24;
    private static final Key SKILL_FONT = Key.key("blockdead", "skill");
    private static final Title.Times SKILL_TIMES =
            Title.Times.times(Duration.ZERO, Duration.ofMillis(300), Duration.ZERO);
    private static final double TERROR_RADIUS = 32;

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
        int locker = -1;
        int wiggles;
        /** 몸부림 누적 시간(초), 마지막으로 몸부림친 틱 + 여유. */
        double wiggleTime;
        int wiggleUntil;
        /** 2단계에서 놓친 스킬 체크 수 (원작: 최대 3번까지 20초씩 줄어든다). */
        int struggleFails;
        /** 상태 이상: 노출(한 대에 쓰러짐)이 끝나는 틱, 깊은 상처 남은 초(0 이면 없음), 상처 꿰매기 진행. */
        int exposedUntil;
        double deepWound;
        double mend;
        /** 들고 있는 아이템과 남은 사용량(초). */
        Item item;
        double charges;
        boolean lightOn;
        double blindAim;
        /** 내면의 힘: 토템을 정화했다, 로커에서 치료되는 틱. */
        boolean innerReady;
        int innerAt;
        double stageLeft;
        double bleedLeft;
        double heal;
        double rescue;
        /** 1단계에서 혼자 빠져나오기 시도 횟수 (원작 최대 3번, 4%). */
        int selfTries;
        int nextTry;
        /** 2단계: 마지막으로 스페이스를 누른 틱. */
        int lastStruggle;
        /** 구출된 뒤 한 번 맞아도 쓰러지지 않는 보호가 끝나는 틱. */
        int protectedUntil;
        /** 희생 연출이 시작된 틱. 0 이면 아님. */
        int sacrificeAt;
        EntityLegs legs;
        /** 다리가 내려오기 시작한 틱. */
        int legsAt;
        /** 엉성한 도살자에 맞음: 다 나을 때까지 치료가 느리다. */
        boolean mangled;
        /** 결정적인 일격을 쓸 수 있는 마지막 틱, 썼는지. */
        int dsUntil;
        boolean dsUsed;
        int nextGroan;
        int exhaustedUntil;
        boolean wasSprinting;
        /** 생존자 봇이면 몸과 머리(길찾기). 사람이면 null. */
        SBot bot;

        Survivor(UUID id, String name, double bleed) {
            this.id = id;
            this.name = name;
            this.bleedLeft = bleed;
        }

        /** 움직이고 상호작용할 수 있는 상태 (로커 안은 제외). */
        boolean active() {
            return state.standing() && locker < 0;
        }
    }

    static final class Spot {
        final Location block;
        /** 부패한 개입으로 막힌 시간. */
        int blockedUntil;
        double progress;
        boolean done;
        boolean regressing;
        TextDisplay label;
        ItemDisplay model;
        String frame = "";
        float yaw;
        /** 탈출구: 문이 열린 뒤 이 근처로 가면 탈출. 문이 없는 옛 맵은 null. */
        Location exit;
        Location door;
        /** 모델 가운데 (발전기는 2칸 길이라 블록 가운데와 다르다). 누르고 있기 판정에 쓴다. */
        Location target;

        Spot(Location block) {
            this.block = block;
        }

        Location center() {
            return block.clone().add(0.5, 0.5, 0.5);
        }

        Location target() {
            return target != null ? target : center();
        }
    }

    static final class Pallet {
        final Location gap;
        /** 판자가 놓이는 방향. 통로는 그 수직 방향이다. */
        final boolean spanX;
        boolean down;
        boolean broken;
        ItemDisplay model;

        Pallet(Location gap, boolean spanX) {
            this.gap = gap;
            this.spanX = spanX;
        }

        Location center() {
            return gap.clone().add(0.5, 0, 0.5);
        }

        Vector travel() {
            return spanX ? new Vector(0, 0, 1) : new Vector(1, 0, 0);
        }
    }

    static final class Window {
        final Location sill;
        final Vector travel;

        Window(Location sill, Vector travel) {
            this.sill = sill;
            this.travel = travel;
        }

        Location center() {
            return sill.clone().add(0.5, 0, 0.5);
        }
    }

    static final class Locker {
        final Location block;
        final float angle;
        UUID hidden;
        ItemDisplay model;

        Locker(Location block, float angle) {
            this.block = block;
            this.angle = angle;
        }

        Location exit() {
            double dx = -Math.sin(angle);
            double dz = -Math.cos(angle);
            Location at = block.clone().add(0.5 + dx * 1.1, 0, 0.5 + dz * 1.1);
            at.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
            return at;
        }
    }

    private record Hold(String key, int tick) {}

    private record SkillCheck(String key, int appear, int zone, int duration) {}

    private record Move(Location from, Location to, int start, int duration, double arc) {}

    private record Mark(Location at, int until, Color color) {}

    private final ModuleContext ctx;
    private final Settings s;
    private final Arena arena;
    /** 사람마다 고른 퍼크. */
    private final Map<UUID, Set<Perk>> perks = new HashMap<>();
    /** 고른 순서 (HUD 의 마름모 자리). */
    private final Map<UUID, List<Perk>> perkOrder = new HashMap<>();
    private int popUntil;
    /** 끝난 뒤 로비 모닥불 위에 띄울 결과. stop() 이 채운다. */
    final List<Component> results = new ArrayList<>();
    private int hookCount;
    private final World world;
    private final UUID killer;
    private final String killerName;
    private final Runnable onFinish;
    private final NamespacedKey cameraKey;
    private final NamespacedKey jumpKey;
    private final NamespacedKey noJumpKey;
    private final Location arenaCenter;
    private final Map<UUID, Survivor> survivors = new LinkedHashMap<>();
    private final Map<UUID, PlayerSnapshot> snapshots = new LinkedHashMap<>();
    private final Map<UUID, Hold> holds = new HashMap<>();
    private final Map<UUID, SkillCheck> checks = new HashMap<>();
    private final Map<UUID, Integer> nextCheck = new HashMap<>();
    private final Map<UUID, Integer> penaltyUntil = new HashMap<>();
    private final Map<UUID, Integer> heartbeatAt = new HashMap<>();
    private final Map<UUID, Boolean> jumping = new HashMap<>();
    private final Map<UUID, Boolean> using = new HashMap<>();
    /** 지금 손에 쥐여 준 아이템 종류 (같은 걸 매 틱 다시 보내지 않으려고). */
    private final Map<UUID, String> handItem = new HashMap<>();
    /** 작업 손을 쥐여 준 틱과 마지막으로 누르고 있던 틱. 손을 떼면 잠시 뒤 다시 맨손으로. */
    private final Map<UUID, Integer> handSince = new HashMap<>();
    private final Map<UUID, Integer> lastRaised = new HashMap<>();
    /** 화면 왼쪽 아래 HUD 의 내용 (사람마다 좌우 위치만 다르게 그린다). */
    private List<Hud.Row> boardRows = List.of();
    /** 사람마다 HUD 왼쪽 거리 (/bd hud). */
    private final Map<UUID, Integer> hudLeft;
    /** 화면 가장자리 붉은 정도: 0 없음, 1 부상, 2 빈사, 3 피격 순간. */
    private final Map<UUID, Integer> tintLevel = new HashMap<>();
    private final Map<UUID, Integer> flashUntil = new HashMap<>();
    private org.bukkit.scoreboard.Team hookedTeam;
    /** 경기 참가자 팀: 머리 위 이름을 숨긴다. */
    private org.bukkit.scoreboard.Team playersTeam;
    private final NamespacedKey scaleKey;
    private final Map<UUID, Move> moves = new HashMap<>();
    private final Deque<Mark> marks = new ArrayDeque<>();
    private final List<Mark> alerts = new ArrayList<>();
    private final Map<Location, BlockData> changed = new LinkedHashMap<>();
    private final List<Spot> gens = new ArrayList<>();
    private final List<Spot> gates = new ArrayList<>();
    private final List<Location> hooks = new ArrayList<>();
    private final List<ItemDisplay> hookModels = new ArrayList<>();
    /** 갈고리마다 앞(매달리는 쪽)을 보는 각도. */
    private final List<Float> hookYaw = new ArrayList<>();
    /** 희생으로 부서진 갈고리. 다시 쓸 수 없다. */
    private final Set<Integer> brokenHooks = new HashSet<>();
    /** 부서진 갈고리가 다시 고쳐지는 틱 (원작: 희생 뒤 60초). */
    private final Map<Integer, Integer> hookRepairAt = new HashMap<>();
    /** 생존자를 들고 있을 때 살인마에게만 보이는 갈고리 오라 (갈고리 번호 → 빛나는 복제 모델). */
    private final Map<Integer, ItemDisplay> hookAuras = new HashMap<>();
    private static final double WIGGLE_SECONDS = 16;  // 원작: 몸부림 누적 16초면 풀려난다
    private static final int UNHOOK_PROTECTION = 20 * 30;
    /** 업고 있는 쪽 (살인마 또는 봇). */
    private org.bukkit.entity.LivingEntity carrier;
    private final List<Pallet> pallets = new ArrayList<>();
    private final List<Window> windows = new ArrayList<>();
    private final List<Locker> lockers = new ArrayList<>();
    private final List<Location> unusedGens = new ArrayList<>();
    private final int required;

    private BukkitTask ticker;
    private boolean powered;
    private boolean releasing;
    private boolean ended;
    private int doneCount;
    private int startTick;
    private int killerReady;
    private int killerHoldTicks;
    /** 판자 기절이 끝나는 틱. 0 이면 기절 아님. */
    private int stunUntil;
    /** 사람마다 '스페이스: 판자 내리기' 같은 안내를 다시 띄울 수 있는 틱. */
    private final Map<UUID, Integer> hintAt = new HashMap<>();
    private String killerHoldKey;
    private UUID carried;
    private double collapseLeft = -1;
    /** 살인마 혼자 연습: 생존자가 없어도 끝나지 않고, 발전기와 판자가 미리 준비돼 있다. */
    private boolean practice;

    Match(ModuleContext ctx, Settings settings, Arena arena, List<Player> survivorPlayers,
            Player killerPlayer, Runnable onFinish, Map<UUID, Integer> hudLeft) {
        this(ctx, settings, arena, survivorPlayers, killerPlayer, onFinish, hudLeft, 0);
    }

    /** survivorBots: 혼자 살인마를 연습할 때 넣는 생존자 봇 수. */
    Match(ModuleContext ctx, Settings settings, Arena arena, List<Player> survivorPlayers,
            Player killerPlayer, Runnable onFinish, Map<UUID, Integer> hudLeft, int survivorBots) {
        this.ctx = ctx;
        this.hudLeft = hudLeft;
        this.s = settings;
        this.arena = arena;
        this.world = arena.world();
        this.onFinish = onFinish;
        this.killer = killerPlayer == null ? null : killerPlayer.getUniqueId();
        this.killerName = killerPlayer == null ? "없음" : killerPlayer.getName();
        if (killerPlayer != null) {
            perks.put(killerPlayer.getUniqueId(), Perk.loadout(killerPlayer.getUniqueId(), true));
            perkOrder.put(killerPlayer.getUniqueId(), List.copyOf(Perk.chosen(killerPlayer.getUniqueId(), true)));
        }
        for (Player sp : survivorPlayers) {
            perks.put(sp.getUniqueId(), Perk.loadout(sp.getUniqueId(), false));
            perkOrder.put(sp.getUniqueId(), List.copyOf(Perk.chosen(sp.getUniqueId(), false)));
        }
        this.cameraKey = new NamespacedKey(ctx.plugin(), "camera");
        this.jumpKey = new NamespacedKey(ctx.plugin(), "hook_jump");
        this.noJumpKey = new NamespacedKey(ctx.plugin(), "no_jump");
        this.scaleKey = new NamespacedKey(ctx.plugin(), "killer_scale");
        for (Player p : survivorPlayers) {
            survivors.put(p.getUniqueId(), new Survivor(p.getUniqueId(), p.getName(), s.bleedSeconds()));
        }
        String[] botNames = {"Dwight", "Meg", "Claudette", "Jake"};
        for (int b = 0; b < Math.min(4, survivorBots); b++) {
            UUID id = UUID.randomUUID();
            Survivor bv = new Survivor(id, botNames[b], s.bleedSeconds());
            bv.bot = new SBot();
            survivors.put(id, bv);
        }
        int n = survivors.size();
        List<Location> spots = new ArrayList<>(arena.locations(Arena.Kind.GENERATOR));
        this.arenaCenter = average(spots);
        Collections.shuffle(spots);
        int spawned = Math.min(spots.size(), n + s.extraSpawned());
        this.required = Math.max(1, Math.min(spawned, n + s.extraRequired()));
        spots.subList(0, spawned).forEach(l -> gens.add(new Spot(l)));
        unusedGens.addAll(spots.subList(spawned, spots.size()));
        arena.locations(Arena.Kind.GATE).forEach(l -> gates.add(new Spot(l)));
        hooks.addAll(arena.locations(Arena.Kind.HOOK));
        for (Location gap : arena.locations(Arena.Kind.PALLET)) {
            pallets.add(new Pallet(gap, solid(gap, 1, 0) || solid(gap, -1, 0)));
        }
        for (Location sill : arena.locations(Arena.Kind.WINDOW)) {
            boolean wallAlongX = solid(sill, 1, 0) || solid(sill, -1, 0);
            windows.add(new Window(sill, wallAlongX ? new Vector(0, 0, 1) : new Vector(1, 0, 0)));
        }
        for (Location block : arena.locations(Arena.Kind.LOCKER)) {
            lockers.add(new Locker(block, openFacing(block)));
        }
    }

    void practice() {
        practice = true;
        for (Spot g : gens) {
            g.progress = s.repairSeconds() * 0.4;
        }
        for (int i = 0; i < pallets.size(); i += 2) {
            Pallet pallet = pallets.get(i);
            pallet.down = true;
            change(pallet.gap, Material.BARRIER);
            change(pallet.gap.clone().add(0, 1, 0), Material.BARRIER);
            Models.pallet(pallet.model, pallet.spanX, true);
        }
        broadcast(text("살인마 연습: 발전기는 40%에서 시작하고 판자 몇 개는 내려가 있습니다. /bd stop 으로 끝냅니다.",
                NamedTextColor.GRAY));
    }

    static int requiredFor(Settings s, int survivors) {
        return survivors + s.extraRequired();
    }

    // ------------------------------------------------------------------ 시작과 끝

    void begin() {
        startTick = now();
        placeCrows();
        for (Map.Entry<UUID, Set<Perk>> e : perks.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) {
                String list = e.getValue().isEmpty() ? "없음 (로비의 준비물로 고를 수 있습니다)"
                        : String.join(", ", e.getValue().stream().map(x -> x.name).toList());
                p.sendMessage(text("[BD] 퍼크: " + list, NamedTextColor.GRAY));
            }
        }
        if (killerHas(Perk.CORRUPT_INTERVENTION)) {
            Location from = arena.location(Arena.Kind.KILLER);
            if (from != null) {
                List<Spot> far = new ArrayList<>(gens);
                far.sort((a, b) -> Double.compare(b.center().distanceSquared(from), a.center().distanceSquared(from)));
                for (int i = 0; i < Math.min(3, far.size()); i++) {
                    far.get(i).blockedUntil = startTick + 20 * 120;
                }
            }
        }
        List<Location> survivorSpawns = arena.locations(Arena.Kind.SURVIVOR);
        List<Location> killerSpawns = arena.locations(Arena.Kind.KILLER);
        int i = 0;
        for (Survivor v : survivors.values()) {
            if (v.bot != null) {
                spawnSurvivorBot(v, survivorSpawns.get(i++ % survivorSpawns.size()));
                continue;
            }
            Player p = Bukkit.getPlayer(v.id);
            prepare(p, survivorSpawns.get(i++ % survivorSpawns.size()), !s.survivorThirdPerson());
            p.showTitle(Title.title(text("생존자", NamedTextColor.GREEN),
                    text("발전기 " + required + "개를 고치고 탈출하세요", NamedTextColor.GRAY)));
        }
        placeProps();
        Player k = killerPlayer();
        if (k != null) {
            prepare(k, killerSpawns.get(ThreadLocalRandom.current().nextInt(killerSpawns.size())), true);
            k.setWalkSpeed(killerWalk());
            dressKiller(k);
            k.showTitle(Title.title(text("살인마", NamedTextColor.RED),
                    text("생존자를 쓰러뜨려 갈고리에 거세요", NamedTextColor.GRAY)));
        }
        // 이번 판에 쓰지 않는 발전기는 치워 두었다가 끝나면 되돌린다.
        for (Location unused : unusedGens) {
            change(unused, Material.AIR);
        }
        for (Spot g : gens) {
            // 모델 모양대로 보이도록 원래 블록은 경기 동안 보이지 않는 벽으로 바꾼다.
            // 발전기 모델은 2칸 길이라 옆 칸(모델의 오른쪽)도 비어 있으면 막는다.
            float yaw = facing(g.block);
            change(g.block, Material.BARRIER);
            Location side = g.block.clone().add(Math.round(Math.cos(yaw)), 0, Math.round(-Math.sin(yaw)));
            if (side.getBlock().getType().isAir()) {
                change(side, Material.BARRIER);
            }
            g.model = Models.spawn(ctx, g.center(), "generator", yaw, 1f);
            g.yaw = yaw;
            g.target = g.center().add(Math.cos(yaw) * 0.5, 0.3, -Math.sin(yaw) * 0.5);
            g.frame = "generator";
        }
        for (Spot g : gates) {
            g.model = Models.spawn(ctx, g.center(), "exit_switch", facing(g.block), 1f);
        }
        for (Location hook : hooks) {
            float yaw = openFacing(hook);
            hookYaw.add(yaw);
            change(hook, Material.BARRIER);
            change(hook.clone().add(0, -1, 0), Material.BARRIER);
            // 아이템 디스플레이는 모델의 앞(-z)을 반대로 그리므로 반 바퀴 돌린다
            hookModels.add(Models.spawn(ctx, hook.clone().add(0.5, 0.5, 0.5), "hook", (float) (yaw + Math.PI), 2f));
        }
        for (Pallet pallet : pallets) {
            pallet.model = Models.spawn(ctx, pallet.center().add(0, 0.5, 0), "pallet", 0f, 1f);
            Models.pallet(pallet.model, pallet.spanX, false);
        }
        for (Locker locker : lockers) {
            locker.model = Models.spawn(ctx, locker.block.clone().add(0.5, 0.5, 0.5), "locker", (float) (locker.angle + Math.PI), 1.02f);
        }
        org.bukkit.scoreboard.Scoreboard main = Bukkit.getScoreboardManager().getMainScoreboard();
        hookedTeam = main.getTeam("bd_hooked");
        if (hookedTeam == null) {
            hookedTeam = main.registerNewTeam("bd_hooked");
        }
        hookedTeam.color(NamedTextColor.RED);
        hookedTeam.setOption(org.bukkit.scoreboard.Team.Option.NAME_TAG_VISIBILITY,
                org.bukkit.scoreboard.Team.OptionStatus.NEVER);
        playersTeam = main.getTeam("bd_players");
        if (playersTeam == null) {
            playersTeam = main.registerNewTeam("bd_players");
        }
        playersTeam.setOption(org.bukkit.scoreboard.Team.Option.NAME_TAG_VISIBILITY,
                org.bukkit.scoreboard.Team.OptionStatus.NEVER);
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                playersTeam.addEntry(p.getName());
            }
        }
        updateBoard();
        ticker = ctx.runTimer(this::tick, 1L, 1L);
        broadcast(text("경기 시작! 살인마: " + killerName + " / 발전기 " + gens.size() + "개 중 "
                + required + "개 수리", NamedTextColor.GOLD));
        ctx.event("경기 시작: 맵 " + arena.name + ", 살인마 " + killerName + ", 생존자 " + survivors.size());
    }

    private void prepare(Player p, Location at, boolean firstPerson) {
        snapshots.put(p.getUniqueId(), PlayerSnapshot.take(p));
        Music.stop(p);
        p.leaveVehicle();
        p.eject();
        p.getInventory().clear();
        p.getInventory().setHeldItemSlot(0);
        p.setGameMode(GameMode.ADVENTURE);
        p.setFoodLevel(20);
        p.setSaturation(20);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setWalkSpeed(WALK);
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.teleport(at);
        // 원작처럼 점프는 없다. 스페이스는 스킬 체크, 판자, 넘기에만 쓴다.
        addModifier(p, "jump_strength", noJumpKey, -10);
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
        boolean survivorsWon = escaped * 2 >= Math.max(1, survivors.size());
        results.add(text(reason, NamedTextColor.GOLD));
        for (Survivor v : survivors.values()) {
            NamedTextColor color = v.state == State.ESCAPED ? NamedTextColor.GREEN
                    : v.state == State.DEAD ? NamedTextColor.RED : NamedTextColor.GRAY;
            String label = v.state == State.ESCAPED ? "탈출" : v.state == State.DEAD ? "희생" : "중단";
            results.add(text(v.name + "  ", NamedTextColor.WHITE).append(text(label, color))
                    .append(text("  " + scoreLine(v.id, false), NamedTextColor.GRAY)));
        }
        if (killer != null) {
            results.add(text(killerName + "  ", NamedTextColor.WHITE)
                    .append(text("살인마 · 희생 " + dead + "명 · 갈고리 " + hookCount + "회", NamedTextColor.RED))
                    .append(text("  " + scoreLine(killer, true), NamedTextColor.GRAY)));
        }
        results.add(text("발전기 " + doneCount + "/" + required + " · " + (seconds / 60) + "분 " + (seconds % 60) + "초",
                NamedTextColor.GRAY));
        ctx.debug("결과: " + (survivorsWon ? "생존자" : "살인마") + " 우세");
        for (UUID id : new ArrayList<>(snapshots.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                restore(p);
                p.sendMessage(result);
            }
        }
        snapshots.clear();
        for (Spot spot : gens) {
            removeVisuals(spot);
        }
        for (Spot spot : gates) {
            removeVisuals(spot);
        }
        hookModels.forEach(ItemDisplay::remove);
        survivors.values().forEach(Match::removeLegs);
        auras.values().forEach(a -> a.display().remove());
        auras.clear();
        if (bot != null) {
            bot.remove();
            bot = null;
            world.removePluginChunkTickets(ctx.plugin());
            if (difficultyBefore != null) {
                world.setDifficulty(difficultyBefore);
            }
        }
        pallets.forEach(p -> remove(p.model));
        lockers.forEach(l -> remove(l.model));
        changed.forEach((at, data) -> at.getBlock().setBlockData(data, false));
        changed.clear();
        if (hookedTeam != null) {
            hookedTeam.getEntries().forEach(hookedTeam::removeEntry);
        }
        if (playersTeam != null) {
            playersTeam.getEntries().forEach(playersTeam::removeEntry);
        }
        ctx.event("경기 종료: " + reason + " (탈출 " + escaped + ", 사망 " + dead + ")");
        onFinish.run();
    }

    private void restore(Player p) {
        Music.stop(p);
        Music.stopBackground(p);
        releasing = true;
        try {
            if (p.isInsideVehicle()) {
                p.leaveVehicle();
            }
            p.eject();
        } finally {
            releasing = false;
        }
        if (p.getGameMode() == GameMode.SPECTATOR) {
            p.setSpectatorTarget(null);
        }
        clearEffects(p);
        p.setWorldBorder(null);
        unglow(p);
        if (playersTeam != null) {
            playersTeam.removeEntry(p.getName());
        }
        removeModifier(p, "camera_distance", cameraKey);
        removeModifier(p, "scale", scaleKey);
        removeModifier(p, "jump_strength", noJumpKey);
        PlayerSnapshot snapshot = snapshots.remove(p.getUniqueId());
        if (snapshot != null) {
            snapshot.restore(p, arena.location(Arena.Kind.LOBBY));
        }
    }

    /** 서버가 경기 중에 꺼졌을 때 남은 효과를 지운다. 접속할 때 부른다. */
    static void cleanLeftovers(Player p, org.bukkit.plugin.Plugin plugin) {
        removeModifier(p, "camera_distance", new NamespacedKey(plugin, "camera"));
        removeModifier(p, "jump_strength", new NamespacedKey(plugin, "hook_jump"));
        removeModifier(p, "jump_strength", new NamespacedKey(plugin, "no_jump"));
        removeModifier(p, "scale", new NamespacedKey(plugin, "killer_scale"));
        org.bukkit.scoreboard.Scoreboard main = Bukkit.getScoreboardManager().getMainScoreboard();
        for (String team : List.of("bd_players", "bd_hooked")) {
            org.bukkit.scoreboard.Team t = main.getTeam(team);
            if (t != null) {
                t.removeEntry(p.getName());
            }
        }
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
        tickMoves(now);
        tickUse(now);
        tickCarry();
        tickWiggle(now);
        tickHooksExtra(now);
        tickAuras(now);
        tickPerkAuras(now);
        tickSaw(now);
        tickLunge(now);
        tickBot(now);
        tickGenerators(now);
        tickKiller(now);
        for (Survivor v : survivors.values()) {
            tickSurvivor(v, now);
        }
        tickGates();
        tickProps(now);
        tickMori(now);
        if (chased != null && survivors.containsKey(chased)) {
            score(chased, BOLD, 10 * DT);
            score(killer, HUNT, 15 * DT);
        }
        if (ruinActive() || noedActive) {
            score(killer, DEV, 5 * DT);
        }
        tickSkillChecks(now);
        tickHeartbeats(now);
        redStain(now);
        tickMarks(now);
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
        if (now % 5 == 0) {
            updateBoard();
        }
        if (now % 2 == 0) {
            hud(now);
            tint(now);
        }
        if (!practice && survivors.values().stream().noneMatch(v -> v.state.alive())) {
            long escaped = survivors.values().stream().filter(v -> v.state == State.ESCAPED).count();
            stop(escaped * 2 >= survivors.size() ? "생존자 승리" : "살인마 승리");
        }
    }

    /**
     * 우클릭을 누르고 있으면(손 아이템 사용 중) 가까이에서 바라보는 대상을 '유지 중'으로 기록한다.
     * 블록을 정확히 조준하지 않아도 되므로 판정이 넉넉하다.
     */
    private void tickUse(int now) {
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            boolean raised = p.isHandRaised();
            boolean was = using.getOrDefault(id, false);
            using.put(id, raised);
            boolean busy = moves.containsKey(id);
            if (id.equals(killer)) {
                String key = carried != null || busy ? null : killerTarget(p);
                boolean canHook = carried != null && nearestHook(p) >= 0;
                // 식칼은 항상 들고 있고, 부술 대상이나 갈고리가 있을 때만 내리찍기 동작이 된다.
                // 주무기는 전기톱 하나: 좌클릭은 휘두르기(일반 공격), 겨눈 것 없이 우클릭을 누르고 있으면 시동
                setHand(p, killerMotion != null && now < killerMotionUntil ? "killer_saw:" + killerMotion : "killer_saw");
                Survivor pick = carried == null && !busy ? aimedDyingBot(p) : null;
                sawHeld = raised && key == null && !canHook && carried == null && pick == null;
                if (raised && !was && hatchOpen && hatchAt != null && carried == null
                        && p.getLocation().distanceSquared(hatchAt.clone().add(0.5, 0, 0.5)) <= 2.6 * 2.6) {
                    closeHatch(p);
                    continue;
                }
                if (raised && !was && pick != null && !stunned() && !sawBusy() && moriVictim == null) {
                    if (moriAllowed(pick)) {
                        startMori(p, pick);
                    } else {
                        carryBot(p, pick);
                    }
                    continue;
                }
                if (sawBusy()) {
                    continue;
                }
                if (raised && canHook && !was) {
                    tryHook(p);
                } else if (raised && key != null) {
                    holds.put(id, new Hold(key, now));
                }
                continue;
            }
            Survivor v = survivors.get(id);
            String key = v != null && v.active() && !busy ? survivorTarget(p, v) : null;
            // 작업 손은 대상에 우클릭했을 때 쥐여 주고(giveHands), 손을 떼거나 대상이 없어지면 다시 맨손.
            if ("survivor_hands".equals(handItem.get(id))) {
                if (raised) {
                    lastRaised.put(id, now);
                }
                boolean idle = now - lastRaised.getOrDefault(id, 0) > 6 && now - handSince.getOrDefault(id, 0) > 10;
                if (key == null || idle) {
                    setHand(p, null);
                }
            }
            if (raised && key != null) {
                holds.put(id, new Hold(key, now));
            }
        }
    }

    /** 생존자가 무언가에 우클릭했을 때: 바라보는 곳에 할 일이 있으면 작업 손을 쥐여 준다. */
    private void giveHands(Player p) {
        Survivor v = survivors.get(p.getUniqueId());
        if (v == null || !v.active() || moves.containsKey(v.id) || survivorTarget(p, v) == null) {
            return;
        }
        if (!"survivor_hands".equals(handItem.get(v.id))) {
            handSince.put(v.id, now());
            lastRaised.put(v.id, now());
        }
        setHand(p, "survivor_hands");
    }

    private void setHand(Player p, String kind) {
        String current = handItem.get(p.getUniqueId());
        if (java.util.Objects.equals(current, kind)) {
            return;
        }
        handItem.put(p.getUniqueId(), kind);
        org.bukkit.inventory.ItemStack stack = switch (kind == null ? "" : kind) {
            case "survivor_hands" -> Models.tool("survivor_hands", "손");
            case "killer_weapon" -> Models.tool("killer_weapon", "식칼");
            case "killer_weapon:static" -> Models.tool("killer_weapon", "식칼", false);
            case "killer_saw" -> Models.killerHands();
            default -> kind != null && kind.startsWith("killer_saw:") ? Models.killerHands(kind.substring(11)) : null;
        };
        p.getInventory().setItem(0, stack);
        // 3인칭에서 왼손에 든 전기톱 (1인칭에서는 안 보이고 오른손 모델이 두 손을 다 그린다)
        p.getInventory().setItemInOffHand(kind != null && kind.startsWith("killer_saw")
                ? Models.tool("killer_saw_off", "전기톱", false) : null);
    }

    private int nearestHook(org.bukkit.entity.Entity k) {
        return nearestHook(k, 3.5);
    }

    private int nearestHook(org.bukkit.entity.Entity k, double range) {
        int best = -1;
        double bestDistance = range * range;
        for (int i = 0; i < hooks.size(); i++) {
            if (brokenHooks.contains(i)) {
                continue;
            }
            Location center = hooks.get(i).clone().add(0.5, 0.5, 0.5);
            if (center.getWorld().equals(k.getWorld())) {
                double d = center.distanceSquared(k.getLocation());
                if (d <= bestDistance) {
                    bestDistance = d;
                    best = i;
                }
            }
        }
        return best;
    }

    private String survivorTarget(Player p, Survivor self) {
        Location eye = p.getEyeLocation();
        String best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < gens.size(); i++) {
            Spot g = gens.get(i);
            double score = g.done ? Double.NEGATIVE_INFINITY : aim(eye, g.target(), 2.9);
            if (score > bestScore) {
                bestScore = score;
                best = "gen:" + i;
            }
        }
        for (int i = 0; i < totems.size(); i++) {
            Totem t = totems.get(i);
            double score = t.broken ? Double.NEGATIVE_INFINITY : aim(eye, t.at.clone().add(0.5, 0.8, 0.5), 2.6);
            if (score > bestScore) {
                bestScore = score;
                best = "totem:" + i;
            }
        }
        for (int i = 0; i < chests.size(); i++) {
            Chest c = chests.get(i);
            double score = c.opened ? Double.NEGATIVE_INFINITY : aim(eye, c.at.clone().add(0.5, 0.5, 0.5), 2.6);
            if (score > bestScore) {
                bestScore = score;
                best = "chest:" + i;
            }
        }
        for (int i = 0; powered && i < gates.size(); i++) {
            Spot g = gates.get(i);
            double score = g.done ? Double.NEGATIVE_INFINITY : aim(eye, g.center(), 2.6);
            if (score > bestScore) {
                bestScore = score;
                best = "gate:" + i;
            }
        }
        for (Survivor other : survivors.values()) {
            if (other == self || !(other.state == State.INJURED || other.state == State.DYING
                    || other.state == State.HOOKED) || other.locker >= 0) {
                continue;
            }
            org.bukkit.entity.LivingEntity o = bodyOf(other);
            if (o == null) {
                continue;
            }
            double height = other.state == State.DYING ? 0.3 : 1.0;
            double score = aim(eye, o.getLocation().add(0, height, 0), 2.7) + 0.2;
            if (score > bestScore) {
                bestScore = score;
                best = "player:" + other.id;
            }
        }
        return bestScore == Double.NEGATIVE_INFINITY ? null : best;
    }

    private String killerTarget(Player k) {
        Location eye = k.getEyeLocation();
        String best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < gens.size(); i++) {
            Spot g = gens.get(i);
            double score = g.done || g.progress <= 0 ? Double.NEGATIVE_INFINITY : aim(eye, g.target(), 2.9);
            if (score > bestScore) {
                bestScore = score;
                best = "gen:" + i;
            }
        }
        for (int i = 0; i < pallets.size(); i++) {
            Pallet pallet = pallets.get(i);
            double score = !pallet.down || pallet.broken ? Double.NEGATIVE_INFINITY
                    : aim(eye, pallet.center().add(0, 0.5, 0), 2.6);
            if (score > bestScore) {
                bestScore = score;
                best = "pallet:" + i;
            }
        }
        return bestScore == Double.NEGATIVE_INFINITY ? null : best;
    }

    /** 가까우면서 그쪽을 보고 있을수록 큰 값. 범위 밖이거나 등지고 있으면 -무한대. */
    private static double aim(Location eye, Location target, double reach) {
        if (!eye.getWorld().equals(target.getWorld())) {
            return Double.NEGATIVE_INFINITY;
        }
        Vector to = target.toVector().subtract(eye.toVector());
        double distance = to.length();
        if (distance > reach) {
            return Double.NEGATIVE_INFINITY;
        }
        double dot = distance < 0.5 ? 1 : eye.getDirection().dot(to.multiply(1 / distance));
        return dot < 0.4 ? Double.NEGATIVE_INFINITY : dot * 2 - distance * 0.3;
    }

    private void tickGenerators(int now) {
        for (int i = 0; i < gens.size(); i++) {
            Spot g = gens.get(i);
            if (g.done) {
                continue;
            }
            List<Player> repairers = holders("gen:" + i, null);
            if (now < g.blockedUntil) {
                // 부패한 개입: 엔티티가 막아 고칠 수 없다
                if (now % 10 == 0) {
                    world.spawnParticle(Particle.DUST, g.center().add(0, 0.9, 0), 6, 0.4, 0.3, 0.4, 0,
                            new Particle.DustOptions(Color.fromRGB(20, 0, 30), 1.6f));
                    repairers.forEach(p -> notice(p, text("엔티티가 막고 있습니다 (" + (g.blockedUntil - now) / 20 + "초)",
                            NamedTextColor.DARK_PURPLE)));
                }
                repairers = List.of();
            }
            int botsHere = now < g.blockedUntil ? 0 : botsRepairing(i);
            int workers = repairers.size() + botsHere;
            animate(g, workers == 0 ? "generator"
                    : (now / 3) % 2 == 0 ? "generator_run_a" : "generator_run_b");
            if (workers > 0) {
                if (now % 20 == 0) {
                    custom(g.center(), "gen.run", SoundCategory.BLOCKS, 1.6f, 1f);
                }
                g.regressing = false;
                boolean proven = repairers.size() >= 2 && repairers.stream().anyMatch(p -> has(p.getUniqueId(), Perk.PROVE_THYSELF));
                g.progress += rate(workers) * (proven ? 1.15 : 1) * DT;
                for (Player rp : repairers) {
                    score(rp.getUniqueId(), OBJ, 1250 * DT / s.repairSeconds());
                }
                for (Survivor bv : survivors.values()) {
                    if (bv.bot != null && bv.bot.repairGen == i && chaseable(bv)) {
                        score(bv.id, OBJ, 1250 * DT / s.repairSeconds());
                    }
                }
                // 공구상자: 들고 고치는 사람마다 50% 더 (사용량이 줄어든다)
                for (Player rp : repairers) {
                    Survivor rv = survivors.get(rp.getUniqueId());
                    if (rv != null && rv.item == Item.TOOLBOX && rv.charges > 0) {
                        g.progress += rate(1) * 0.5 * DT;
                        rv.charges -= DT;
                    }
                }
                repairers.forEach(p -> maybeSkillCheck(p, "gen:" + gens.indexOf(g), now));
                repairers.forEach(p -> {
                    Survivor rv = survivors.get(p.getUniqueId());
                    if (rv != null && rv.protectedUntil > now) {
                        rv.protectedUntil = 0;
                        notice(p, text("구출 보호가 끝났습니다", NamedTextColor.GRAY));
                    }
                });
                if (g.progress >= s.repairSeconds()) {
                    completeGenerator(g);
                }
            } else if (ruinActive() && g.progress > 0 && !g.regressing) {
                // 저주: 폐허 — 아무도 고치지 않는 발전기는 저절로 되돌아간다
                g.progress = Math.max(0, g.progress - s.regression() * DT);
                if (now % 30 == 0) {
                    sputter(g);
                }
            } else if (g.regressing) {
                if (now % 16 == 0) {
                    sputter(g);
                }
                g.progress -= s.regression() * DT;
                if (g.progress <= 0) {
                    g.progress = 0;
                    g.regressing = false;
                }
            }
        }
    }

    /** 살인마가 우클릭을 유지하는 행동: 발전기 부수기, 판자 부수기. */
    private boolean stunned() {
        return stunUntil > 0 && now() < stunUntil;
    }

    private void tickKiller(int now) {
        if (stunUntil > 0) {
            Player k = killerPlayer();
            if (now < stunUntil) {
                killerHoldKey = null;
                killerHoldTicks = 0;
                if (k != null && k.getWalkSpeed() != 0f) {
                    k.setWalkSpeed(0f);
                }
                if (k != null && now % 4 == 0) {
                    k.getWorld().spawnParticle(Particle.CRIT, k.getEyeLocation().add(0, 0.5, 0), 4, 0.3, 0.1, 0.3, 0.05);
                }
                return;
            }
            stunUntil = 0;
            if (k != null) {
                k.setWalkSpeed(killerWalk());
            }
        }
        String key = killer == null || carried != null ? null : active(holds.get(killer), now);
        double needed = 0;
        if (key != null && key.startsWith("gen:")) {
            Spot g = gens.get(Integer.parseInt(key.substring(4)));
            if (!g.done && g.progress > 0 && !g.regressing && !powered) {
                needed = s.kickSeconds() * (killerHas(Perk.BRUTAL_STRENGTH) ? 0.8 : 1);
            }
        } else if (key != null && key.startsWith("pallet:")) {
            Pallet pallet = pallets.get(Integer.parseInt(key.substring(7)));
            if (pallet.down && !pallet.broken) {
                needed = s.palletBreakSeconds() * (killerHas(Perk.BRUTAL_STRENGTH) ? 0.8 : 1);
            }
        }
        if (needed <= 0) {
            killerHoldKey = null;
            killerHoldTicks = 0;
            return;
        }
        if (!key.equals(killerHoldKey)) {
            killerHoldKey = key;
            killerHoldTicks = 0;
        }
        Player k = killerPlayer();
        killerHoldTicks++;
        if (killerHoldTicks < Math.round(needed * 20)) {
            return;
        }
        killerHoldKey = null;
        killerHoldTicks = 0;
        if (key.startsWith("gen:")) {
            Spot g = gens.get(Integer.parseInt(key.substring(4)));
            g.progress = Math.max(0, g.progress - s.repairSeconds() * s.kickPercent() / 100);
            if (killerHas(Perk.POP) && now < popUntil) {
                g.progress = Math.max(0, g.progress - s.repairSeconds() * 0.20);
                popUntil = 0;
                notice(k, text("팝 고즈 더 위즐", NamedTextColor.GOLD));
            }
            g.regressing = g.progress > 0;
            custom(g.center(), "gen.kick", SoundCategory.BLOCKS, 2f, 1f);
            damaged(g);
            ctx.event("발전기 부숨");
            score(killer, BRUT, 100);
        } else {
            Pallet pallet = pallets.get(Integer.parseInt(key.substring(7)));
            pallet.broken = true;
            unchange(pallet.gap);
            unchange(pallet.gap.clone().add(0, 1, 0));
            remove(pallet.model);
            pallet.model = null;
            sound(pallet.center(), Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1.5f, 1f);
            ctx.event("판자 부숨");
            score(killer, BRUT, 100);
        }
    }

    private void tickSurvivor(Survivor v, int now) {
        if (v.bot != null) {
            tickSurvivorBot(v, now);
            return;
        }
        Player p = Bukkit.getPlayer(v.id);
        if (p == null) {
            return;
        }
        if (now % 5 == 0) {
            hint(p, v, now);
        }
        // 전력 질주: 뛰기 시작하는 순간
        boolean sprinting = v.active() && p.isSprinting();
        if (sprinting && !v.wasSprinting && has(v.id, Perk.SPRINT_BURST) && now >= v.exhaustedUntil) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 2, false, false));
            v.exhaustedUntil = now + 60 + 20 * 40;
            notice(p, text("전력 질주", NamedTextColor.AQUA));
        }
        v.wasSprinting = sprinting;
        // 다친 사람의 신음 (강철 의지면 조용)
        if ((v.state == State.INJURED || v.state == State.DYING) && now >= v.nextGroan) {
            v.nextGroan = now + ThreadLocalRandom.current().nextInt(50, 100);
            if (!has(v.id, Perk.IRON_WILL)) {
                world.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, SoundCategory.PLAYERS, 0.45f,
                        (float) ThreadLocalRandom.current().nextDouble(0.55, 0.7));
            }
        }
        // 구출 보호 중 10% 빠르게
        if (v.active()) {
            float want = now < v.protectedUntil ? WALK * 1.1f : WALK;
            float cur = p.getWalkSpeed();
            if ((Math.abs(cur - WALK) < 1e-4 || Math.abs(cur - WALK * 1.1f) < 1e-4) && Math.abs(cur - want) > 1e-4) {
                p.setWalkSpeed(want);
            }
        }
        double mangled = v.mangled ? 0.75 : 1;
        switch (v.state) {
            case INJURED -> {
                List<Player> healers = helpers(v, p);
                // 자가 치유: 웅크리고 가만히 있으면 혼자, 절반 속도
                boolean still = p.getVelocity().clone().setY(0).lengthSquared() < 0.002;
                if (healers.isEmpty() && has(v.id, Perk.SELF_CARE) && p.isSneaking() && still && v.locker < 0) {
                    holds.put(v.id, new Hold("player:" + v.id, now));
                    v.heal += 0.5 * mangled * DT;
                    maybeSkillCheck(p, "player:" + v.id, now);
                    if (v.heal >= s.healSeconds()) {
                        v.heal = 0;
                        v.state = State.HEALTHY;
                        v.mangled = false;
                        notice(p, text("치료 완료", NamedTextColor.GREEN));
                    }
                }
                if (!healers.isEmpty()) {
                    v.heal += rate(healers.size()) * mangled * DT;
                    healers.forEach(h -> score(h.getUniqueId(), ALT, 1000 * DT / s.healSeconds()));
                    healers.forEach(h -> maybeSkillCheck(h, "player:" + v.id, now));
                    if (v.heal >= s.healSeconds()) {
                        v.heal = 0;
                        v.state = State.HEALTHY;
                        v.mangled = false;
                        notice(p, text("치료 완료", NamedTextColor.GREEN));
                    }
                }
            }
            case DYING -> {
                List<Player> healers = helpers(v, p);
                if (!healers.isEmpty()) {
                    v.heal += rate(healers.size()) * DT;
                    healers.forEach(h -> score(h.getUniqueId(), ALT, 1000 * DT / s.healSeconds()));
                    healers.forEach(h -> maybeSkillCheck(h, "player:" + v.id, now));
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
        int now = now();
        Location spot = hookSpot(v.hook);
        if (v.sacrificeAt > 0) {
            tickSacrifice(v, p, spot, now - v.sacrificeAt);
            return;
        }
        // 원작처럼 매달린 사람은 바깥쪽만 볼 수 있다 (뒤로 돌면 갈고리 기둥이 화면을 가린다)
        float look = p.getLocation().getYaw();
        float turn = wrap(look - spot.getYaw());
        // 스페이스를 두 번 누르면 비행이 꺼져 바닥에 내려서던 문제: 매달린 동안은 계속 띄운다
        if (!p.isFlying()) {
            p.setAllowFlight(true);
            p.setFlying(true);
        }
        if (p.getLocation().distanceSquared(spot) > 0.01 || Math.abs(turn) > 75f) {
            spot.setPitch(p.getLocation().getPitch());
            spot.setYaw(spot.getYaw() + Math.max(-70f, Math.min(70f, turn)));
            p.teleport(spot);
        }
        Set<Player> rescuers = new LinkedHashSet<>(holders("player:" + v.id, v.id));
        rescuers.addAll(holders("hook:" + v.hook, v.id));
        if (!rescuers.isEmpty()) {
            v.rescue += DT;
            if (v.rescue >= s.rescueSeconds()) {
                unhook(v, p, rescuers.iterator().next());
            }
            return;
        }
        v.rescue = 0;
        if (v.hookStage >= 2) {
            animateLegs(v, spot, now);
            // 원작처럼 버티기 스킬 체크가 2~4초마다 뜬다. 놓치면 남은 시간이 크게 줄어든다.
            if (!checks.containsKey(v.id) && now >= v.lastStruggle) {
                int zone = ThreadLocalRandom.current().nextInt(8, 20);
                checks.put(v.id, new SkillCheck("struggle", now + 8, zone, CELLS));
                p.playSound(p, "blockdead:skill.warn", SoundCategory.PLAYERS, 1f, 1f);
                v.lastStruggle = now + 8 + CELLS + ThreadLocalRandom.current().nextInt(40, 80);
            }
        }
        v.stageLeft -= DT;
        if (v.stageLeft <= 0) {
            if (v.hookStage == 1) {
                enterStruggle(v, p);
                p.sendMessage(text("갈고리 2단계: 스페이스를 계속 눌러 버티세요. 다음에 걸리면 희생됩니다.", NamedTextColor.RED));
            } else {
                v.hookStage = 3;
                sacrifice(v, p);
            }
        }
    }

    /** 갈고리에 걸린 사람의 스페이스: 1단계는 혼자 빠져나오기 시도, 2단계는 버티기. */
    private void hookedJump(Player p, Survivor v) {
        int now = now();
        if (v.sacrificeAt > 0) {
            return;
        }
        if (v.hookStage >= 2) {
            return; // 2단계는 스킬 체크로 버틴다 (스페이스는 스킬 체크 판정에 쓰인다)
        }
        if (now < v.nextTry) {
            return;
        }
        if (v.selfTries >= 3) {
            notice(p, text("더 시도할 수 없습니다. 동료를 기다리세요", NamedTextColor.GRAY));
            return;
        }
        v.selfTries++;
        v.nextTry = now + 40;
        if (ThreadLocalRandom.current().nextDouble() < 0.04) {
            unhook(v, p, null);
            return;
        }
        v.stageLeft = Math.max(1, v.stageLeft - 20);
        sound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, 1f, 0.8f);
        notice(p, text("실패했습니다 (" + v.selfTries + "/3) · 남은 시간이 줄었습니다", NamedTextColor.RED));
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
            List<Player> openers = holders("gate:" + i, null);
            if (!openers.isEmpty()) {
                gate.progress += DT;
                openers.forEach(op -> score(op.getUniqueId(), OBJ, 1250 * DT / s.gateSeconds()));
            }
            {
                if (gate.progress >= s.gateSeconds()) {
                    gate.done = true;
                    anyOpen = true;
                    Models.set(gate.model, "exit_switch_open");
                    sound(gate.center(), Sound.BLOCK_IRON_DOOR_OPEN, 2f, 0.6f);
                    openDoor(gate);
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
            if (p == null || !v.active()) {
                continue;
            }
            for (Spot gate : gates) {
                if (gate.done && p.getWorld().equals(world) && escaped(p.getLocation(), gate, radius)) {
                    v.state = State.ESCAPED;
                    checks.remove(v.id);
                    clearEffects(p);
                    p.setGameMode(GameMode.SPECTATOR);
                    p.showTitle(Title.title(text("탈출 성공", NamedTextColor.GREEN), Component.empty()));
                    broadcast(text(v.name + " 님이 탈출했습니다", NamedTextColor.GREEN));
                    ctx.event("탈출: " + v.name);
                    score(v.id, SURV, 5000);
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ 스킬 체크

    private void maybeSkillCheck(Player p, String key, int now) {
        UUID id = p.getUniqueId();
        if (checks.containsKey(id) || now < nextCheck.getOrDefault(id, 0)) {
            return;
        }
        double chance = 1.0 / (s.skillCheckSeconds() * 20);
        org.bukkit.entity.LivingEntity hunterNow = hunter();
        if (killerHas(Perk.UNNERVING) && hunterNow != null && hunterNow.getWorld().equals(p.getWorld())
                && hunterNow.getLocation().distanceSquared(p.getLocation()) <= TERROR_RADIUS * TERROR_RADIUS) {
            chance *= 1.8;
        }
        if (ThreadLocalRandom.current().nextDouble() >= chance) {
            return;
        }
        // 원작처럼 원의 아래쪽 절반 어딘가에 구간이 생긴다 (위쪽 0시 = 0칸).
        int zone = ThreadLocalRandom.current().nextInt(8, 20);
        checks.put(id, new SkillCheck(key, now + 8, zone, CELLS));
        p.playSound(p, "blockdead:skill.warn", SoundCategory.PLAYERS, 1f, 1f);
    }

    private void tickSkillChecks(int now) {
        for (Map.Entry<UUID, SkillCheck> entry : new ArrayList<>(checks.entrySet())) {
            Player p = Bukkit.getPlayer(entry.getKey());
            SkillCheck c = entry.getValue();
            boolean free = c.key().equals("ds") || c.key().equals("struggle");
            if (p == null || (!free && !c.key().equals(active(holds.get(entry.getKey()), now)))) {
                // 손을 뗐으면 조용히 취소한다 (원작도 진행도는 그대로 남는다).
                checks.remove(entry.getKey());
                if (p != null) {
                    p.clearTitle();
                }
                continue;
            }
            int pos = now - c.appear();
            if (pos >= c.duration()) {
                resolve(p, c, -1);
                continue;
            }
            p.showTitle(Title.title(skillCircle(c.zone(), pos), text("스페이스", NamedTextColor.GRAY), SKILL_TIMES));
        }
    }

    /** 리소스팩 글꼴(blockdead:skill)의 원, 구간, 바늘을 한 자리에 겹쳐 그린다. needle 이 음수면 바늘 없이. */
    private static Component skillCircle(int zone, int needle) {
        String back = String.valueOf((char) 0xF000);
        TextComponent.Builder circle = Component.text()
                .append(Component.text(String.valueOf((char) 0xE000), NamedTextColor.GRAY).font(SKILL_FONT))
                .append(Component.text(back).font(SKILL_FONT))
                .append(Component.text(String.valueOf((char) (0xE100 + zone)), NamedTextColor.WHITE).font(SKILL_FONT));
        if (needle >= 0) {
            circle.append(Component.text(back).font(SKILL_FONT))
                    .append(Component.text(String.valueOf((char) (0xE200 + needle)), NamedTextColor.RED)
                            .font(SKILL_FONT));
        }
        return circle.build();
    }

    private void judge(Player p, SkillCheck c) {
        int now = now();
        if (now < c.appear()) {
            return;
        }
        // 입력은 항상 늦게 도착한다(일찍 도착하는 일은 없다). 그래서 보정은 한쪽(늦음)으로만 한다.
        //   - 핑의 절반(가는 데 걸린 시간)만큼 되돌려 그 사람이 누른 순간의 바늘 자리를 구한다.
        //   - 그래도 남는 0~1틱 흔들림 때문에 대성공 칸 다음 한 틱까지 대성공으로 친다.
        //   - 대성공 칸보다 먼저 누르면 원작처럼 실패다.
        int pos = Math.max(c.appear(), now - Math.round(p.getPing() / 100f)) - c.appear();
        int z = c.zone();
        int grade = pos == z || pos == z + 1 ? 2 : pos >= z + 2 && pos <= z + 4 ? 1 : -1;
        resolve(p, c, grade);
    }

    /** grade: 2 대성공, 1 성공, -1 실패. */
    private void resolve(Player p, SkillCheck c, int grade) {
        UUID id = p.getUniqueId();
        int now = now();
        checks.remove(id);
        nextCheck.put(id, now + 60);
        p.clearTitle();
        if (c.key().equals("ds")) {
            decisive(p, grade);
            return;
        }
        if (c.key().equals("struggle")) {
            Survivor v = survivors.get(id);
            if (v == null || v.state != State.HOOKED || v.sacrificeAt > 0) {
                return;
            }
            if (grade >= 1) {
                p.playSound(p, "blockdead:skill." + (grade == 2 ? "great" : "good"), SoundCategory.PLAYERS, 1f, 1f);
                notice(p, text(grade == 2 ? "대성공!" : "버팀", grade == 2 ? NamedTextColor.GOLD : NamedTextColor.WHITE));
            } else {
                if (v.struggleFails < 3) {
                    v.struggleFails++;
                    v.stageLeft -= 20;
                }
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, 1f, 0.7f);
                notice(p, text("놓쳤습니다! 남은 시간이 20초 줄었습니다", NamedTextColor.RED));
                if (v.stageLeft <= 0) {
                    v.hookStage = 3;
                    sacrifice(v, p);
                }
            }
            return;
        }
        boolean gen = c.key().startsWith("gen:");
        Spot g = gen ? gens.get(Integer.parseInt(c.key().substring(4))) : null;
        Survivor target = gen ? null : survivors.get(UUID.fromString(c.key().substring(7)));
        double max = gen ? s.repairSeconds() : s.healSeconds();
        if (grade == 2) {
            notice(p, text("대성공!", NamedTextColor.GOLD));
            p.playSound(p, "blockdead:skill.great", SoundCategory.PLAYERS, 1f, 1f);
            add(g, target, max * 0.01);
        } else if (grade == 1) {
            notice(p, text("성공", NamedTextColor.WHITE));
            p.playSound(p, "blockdead:skill.good", SoundCategory.PLAYERS, 1f, 1f);
        } else {
            notice(p, text("실패!", NamedTextColor.RED));
            penaltyUntil.put(id, now + 60);
            add(g, target, -max * 0.10);
            if (g != null) {
                custom(g.center(), "skill.fail", SoundCategory.BLOCKS, 2f, 1f);
                world.spawnParticle(Particle.LARGE_SMOKE, g.center().add(0, 0.8, 0), 12, 0.3, 0.3, 0.3, 0.02);
                Player k = killerPlayer();
                if (k != null) {
                    alerts.add(new Mark(g.center(), now + 60, Color.YELLOW));
                }
                ctx.event("스킬 체크 실패: " + p.getName());
            } else {
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, 0.6f, 1.5f);
            }
        }
    }

    private static void add(Spot g, Survivor target, double amount) {
        if (g != null && !g.done) {
            g.progress = Math.max(0, g.progress + amount);
        } else if (target != null) {
            target.heal = Math.max(0, target.heal + amount);
        }
    }

    // ------------------------------------------------------------------ 소리와 흔적

    /** 지금 쫓기는 생존자. 원작처럼 한 번에 한 명. */
    private UUID chased;
    private int chaseSeen;
    private final Map<UUID, Integer> chaseBuild = new HashMap<>();

    /** 살인마가 생존자를 보고 있는지: 가리는 것 없이, 바라보는 방향 40도 안. */
    private static boolean sees(org.bukkit.entity.LivingEntity k, Player p) {
        if (!k.getWorld().equals(p.getWorld()) || !k.hasLineOfSight(p)) {
            return false;
        }
        Vector look = k.getLocation().getDirection().setY(0);
        Vector to = p.getLocation().toVector().subtract(k.getLocation().toVector()).setY(0);
        if (look.lengthSquared() < 1e-4 || to.lengthSquared() < 1e-4) {
            return true;
        }
        return look.normalize().dot(to.normalize()) > Math.cos(Math.toRadians(40));
    }

    private static boolean chaseable(Survivor v) {
        return v.active() && (v.state == State.HEALTHY || v.state == State.INJURED);
    }

    /**
     * 음악: 공포 반경(심장, 세 겹)과 추격. 원작처럼 살인마가 생존자를 보며 쫓으면 추격 음악,
     * 8초 동안 놓치거나 멀어지면 끝난다.
     */
    private void tickHeartbeats(int now) {
        if (now % 2 != 0) {
            return;
        }
        org.bukkit.entity.LivingEntity k = hunter();
        if (chased != null) {
            Survivor v = survivors.get(chased);
            Player p = Bukkit.getPlayer(chased);
            if (k == null || p == null || v == null || !chaseable(v) || carried != null
                    || !p.getWorld().equals(k.getWorld()) || p.getLocation().distance(k.getLocation()) > 32) {
                chased = null;
            } else if (sees(k, p)) {
                chaseSeen = now;
            } else if (now - chaseSeen > 160) {
                chased = null;
            }
        }
        if (chased == null && k != null && carried == null) {
            for (Survivor v : survivors.values()) {
                Player p = Bukkit.getPlayer(v.id);
                if (p == null || !chaseable(v) || !p.getWorld().equals(k.getWorld())) {
                    chaseBuild.remove(v.id);
                    continue;
                }
                double d = p.getLocation().distance(k.getLocation());
                if (d <= 18 && (p.isSprinting() || d < 10) && sees(k, p)) {
                    int build = chaseBuild.merge(v.id, 2, Integer::sum);
                    if (build >= 16) {
                        chased = v.id;
                        chaseSeen = now;
                        chaseBuild.clear();
                        Music.sting(p, "music.chase_start", 1f);
                        if (k instanceof Player kp) {
                            Music.sting(kp, "music.chase_start", 0.8f);
                        }
                        ctx.debug("추격 시작: " + v.name);
                        break;
                    }
                } else {
                    chaseBuild.remove(v.id);
                }
            }
        }
        for (Survivor v : survivors.values()) {
            Player p = Bukkit.getPlayer(v.id);
            if (p == null) {
                continue;
            }
            if (!v.state.alive()) {
                Music.stop(p);
                continue;
            }
            if (v.id.equals(chased)) {
                Music.play(p, "music.chase", 1f, true);
                continue;
            }
            double d = k == null || !p.getWorld().equals(k.getWorld()) ? 999 : p.getLocation().distance(k.getLocation());
            if (d > TERROR_RADIUS) {
                if (Music.current(p) != null && !"music.tr1".equals(Music.current(p))) {
                    Music.play(p, "music.tr1", 0.35f, false);
                } else if (d > TERROR_RADIUS + 4) {
                    Music.stop(p);
                }
                continue;
            }
            int level = d <= 12 ? 3 : d <= 22 ? 2 : 1;
            String track = "music.tr" + level;
            String current = Music.current(p);
            int currentLevel = current != null && current.startsWith("music.tr") ? current.charAt(8) - '0' : 0;
            float volume = (float) (0.45 + 0.55 * (1 - d / TERROR_RADIUS));
            Music.play(p, track, volume, level > currentLevel || "music.chase".equals(current));
        }
        if (k instanceof Player kp) {
            if (chased != null) {
                Music.play(kp, "music.chase", 0.85f, true);
            } else if (Music.current(kp) != null) {
                Music.stop(kp);
            }
        }
        // 바닥에 깔리는 배경음: 평소엔 녹슨 밤, 탈출구가 열리면 엔드게임
        boolean endgame = collapseLeft >= 0;
        String background = endgame ? "music.endgame" : "music.ambient";
        float backgroundVolume = endgame ? 0.8f : 0.3f;
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            Survivor v = survivors.get(id);
            if (v != null && !v.state.alive()) {
                Music.stopBackground(p);
            } else {
                Music.background(p, background, backgroundVolume);
            }
        }
        tickAmbience(now);
    }

    /** 까마귀 자리. 생존자가 뛰어 지나가면 날아오르며 울어 위치를 알린다 (원작처럼). */
    private record Crow(Location at, int[] calmAt) {}

    private final List<Crow> crows = new ArrayList<>();

    private void placeCrows() {
        List<Location> spots = new ArrayList<>();
        pallets.forEach(p -> spots.add(p.center()));
        windows.forEach(w -> spots.add(w.center()));
        hooks.forEach(h -> spots.add(h.clone().add(0.5, -1, 0.5)));
        Collections.shuffle(spots);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (Location spot : spots) {
            if (crows.size() >= 18) {
                break;
            }
            double angle = r.nextDouble(Math.PI * 2);
            Location at = spot.clone().add(Math.cos(angle) * 2.5, 0.2, Math.sin(angle) * 2.5);
            boolean far = true;
            for (Crow c : crows) {
                if (c.at().distanceSquared(at) < 12 * 12) {
                    far = false;
                    break;
                }
            }
            if (far) {
                crows.add(new Crow(at, new int[] {0}));
            }
        }
    }

    /** 환경음: 가끔 멀리서 쇠 삐걱임, 까마귀, 바람. 놀란 까마귀. */
    private void tickAmbience(int now) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (now % 20 == 0) {
            for (UUID id : snapshots.keySet()) {
                Player p = Bukkit.getPlayer(id);
                Survivor v = survivors.get(id);
                if (p == null || (v != null && !v.state.alive())) {
                    continue;
                }
                double roll = r.nextDouble();
                if (roll < 0.04) {
                    p.playSound(around(p, 18, 30), "blockdead:amb.crow", SoundCategory.AMBIENT, 0.6f,
                            (float) r.nextDouble(0.9, 1.1));
                }
            }
        }
        if (now % 5 != 0) {
            return;
        }
        for (Crow crow : crows) {
            if (now < crow.calmAt()[0]) {
                continue;
            }
            for (Survivor v : survivors.values()) {
                Player p = Bukkit.getPlayer(v.id);
                if (p == null || !v.active() || !p.isSprinting() || !p.getWorld().equals(world)
                        || p.getLocation().distanceSquared(crow.at()) > 4.5 * 4.5) {
                    continue;
                }
                crow.calmAt()[0] = now + 20 * 25;
                world.playSound(crow.at(), "blockdead:amb.crow_fly", SoundCategory.AMBIENT, 2.5f,
                        (float) r.nextDouble(0.9, 1.1));
                Particle.DustOptions black = new Particle.DustOptions(Color.fromRGB(18, 18, 22), 1.5f);
                for (int i = 0; i < 8; i++) {
                    Location up = crow.at().clone().add(r.nextDouble(-0.6, 0.6), 0.3 + i * 0.45, r.nextDouble(-0.6, 0.6));
                    world.spawnParticle(Particle.DUST, up, 3, 0.25, 0.15, 0.25, 0, black);
                }
                break;
            }
        }
    }

    private static Location around(Player p, double min, double max) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double angle = r.nextDouble(Math.PI * 2);
        double d = r.nextDouble(min, max);
        return p.getLocation().add(Math.cos(angle) * d, r.nextDouble(0, 4), Math.sin(angle) * d);
    }

    /** 달리는 생존자의 흔적과 부상자의 핏자국. 살인마에게만 보인다. */
    private void tickMarks(int now) {
        Player k = killerPlayer();
        if (k == null) {
            return;
        }
        if (now % 4 == 0) {
            for (Survivor v : survivors.values()) {
                Player p = Bukkit.getPlayer(v.id);
                if (p == null || !v.active() || moves.containsKey(v.id)) {
                    continue;
                }
                if (p.isSprinting()) {
                    marks.addLast(new Mark(p.getLocation().add(0, 0.1, 0), now + 140, Color.fromRGB(230, 120, 30)));
                }
                if (now % (v.mangled ? 10 : 20) == 0 && (v.state == State.INJURED || v.state == State.DYING)) {
                    marks.addLast(new Mark(p.getLocation().add(0, 0.1, 0), now + 100, Color.fromRGB(150, 0, 0)));
                }
            }
        }
        if (now % 5 != 0) {
            return;
        }
        while (!marks.isEmpty() && marks.peekFirst().until() < now) {
            marks.removeFirst();
        }
        for (Mark mark : marks) {
            if (mark.at().getWorld().equals(k.getWorld())) {
                k.spawnParticle(Particle.DUST, mark.at(), 2, 0.25, 0.02, 0.25, 0,
                        new Particle.DustOptions(mark.color(), 1.1f));
            }
        }
        alerts.removeIf(a -> a.until() < now);
        for (Mark alert : alerts) {
            for (double h = 1; h <= 5; h += 0.5) {
                k.spawnParticle(Particle.DUST, alert.at().clone().add(0, h, 0), 1, 0.05, 0.05, 0.05, 0,
                        new Particle.DustOptions(alert.color(), 1.6f));
            }
        }
    }

    // ------------------------------------------------------------------ 판자, 창틀, 로커

    private void tickMoves(int now) {
        for (Map.Entry<UUID, Move> entry : new ArrayList<>(moves.entrySet())) {
            Player p = Bukkit.getPlayer(entry.getKey());
            Move m = entry.getValue();
            if (p == null) {
                moves.remove(entry.getKey());
                continue;
            }
            double t = Math.min(1, (now - m.start()) / (double) m.duration());
            Location at = m.from().clone().add(m.to().clone().subtract(m.from()).toVector().multiply(t));
            at.add(0, Math.sin(Math.PI * t) * m.arc(), 0);
            at.setYaw(p.getLocation().getYaw());
            at.setPitch(p.getLocation().getPitch());
            p.teleport(at);
            p.setFallDistance(0);
            if (t >= 1) {
                moves.remove(entry.getKey());
            }
        }
    }

    /** 스페이스: 스킬 체크, 판자 내리기, 넘기. */
    void onJump(Player p, boolean jump) {
        UUID id = p.getUniqueId();
        boolean was = jumping.getOrDefault(id, false);
        jumping.put(id, jump);
        if (!jump || was || !involves(id) || moves.containsKey(id)) {
            return;
        }
        SkillCheck c = checks.get(id);
        if (c != null) {
            judge(p, c);
            return;
        }
        Survivor v = survivors.get(id);
        boolean isKiller = id.equals(killer);
        if (v != null && v.state == State.HOOKED) {
            hookedJump(p, v);
            return;
        }
        if (!isKiller && (v == null || !v.active())) {
            return;
        }
        if (isKiller && (stunned() || sawBusy())) {
            return;
        }
        Location at = p.getLocation();
        if (!isKiller && hatchOpen && hatchAt != null && flat(at, hatchAt.clone().add(0.5, 0, 0.5)) <= 1.3 * 1.3
                && Math.abs(at.getY() - hatchAt.getY()) < 1.2 && v != null && v.active()) {
            escapeBy(v, p, "해치");
            return;
        }
        if (!isKiller) {
            for (Pallet pallet : pallets) {
                if (!pallet.down && !pallet.broken && flat(at, pallet.center()) <= 1.8 * 1.8) {
                    dropPallet(p, pallet);
                    return;
                }
            }
            for (Pallet pallet : pallets) {
                if (pallet.down && !pallet.broken && flat(at, pallet.center()) <= 1.6 * 1.6) {
                    // 원작: 달리면서 넘으면 빠른 넘기 (살인마에게 큰 소리 알림), 아니면 느리게
                    boolean fast = p.isSprinting();
                    vault(p, pallet.center(), pallet.travel(), fast ? 10 : 16, 0.9);
                    if (fast) {
                        loudNoise(pallet.center());
                    }
                    return;
                }
            }
        }
        if (isKiller && carried != null) {
            return;
        }
        for (Window window : windows) {
            if (flat(at, window.center()) <= 1.5 * 1.5 && Math.abs(at.getY() - window.sill.getY()) < 1.2) {
                boolean fast = !isKiller && p.isSprinting();
                vault(p, window.center(), window.travel, isKiller ? 30 : fast ? 10 : 18, 1.4);
                if (fast) {
                    loudNoise(window.center());
                }
                if (isKiller) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20, 2, false, false));
                }
                return;
            }
        }
    }

    private void vault(Player p, Location center, Vector travel, int duration, double arc) {
        Location from = p.getLocation();
        double side = Math.signum(from.toVector().subtract(center.toVector()).dot(travel));
        if (side == 0) {
            side = 1;
        }
        Location to = center.clone().subtract(travel.clone().multiply(side * 1.3));
        to.setY(from.getY());
        moves.put(p.getUniqueId(), new Move(from, to, now(), duration, arc));
        sound(center, Sound.ITEM_ARMOR_EQUIP_LEATHER, 1f, 0.8f);
    }

    private void dropPallet(Player p, Pallet pallet) {
        // 통로 안에 서 있는 사람은 바깥으로 밀어 내 판자(보이지 않는 벽)에 끼지 않게 한다.
        for (UUID id : snapshots.keySet()) {
            Player inside = Bukkit.getPlayer(id);
            if (inside != null && inside.getWorld().equals(world)
                    && flat(inside.getLocation(), pallet.center()) < 0.75 * 0.75
                    && Math.abs(inside.getLocation().getY() - pallet.gap.getY()) < 1.5) {
                double side = Math.signum(inside.getLocation().toVector()
                        .subtract(pallet.center().toVector()).dot(pallet.travel()));
                Location out = pallet.center().add(pallet.travel().multiply(side == 0 ? 1 : side * 1.1));
                out.setY(inside.getLocation().getY());
                out.setYaw(inside.getLocation().getYaw());
                out.setPitch(inside.getLocation().getPitch());
                moves.remove(id);
                inside.teleport(out);
            }
        }
        pallet.down = true;
        change(pallet.gap, Material.BARRIER);
        change(pallet.gap.clone().add(0, 1, 0), Material.BARRIER);
        Models.pallet(pallet.model, pallet.spanX, true);
        sound(pallet.center(), Sound.BLOCK_WOODEN_DOOR_CLOSE, 2f, 0.5f);
        ctx.event("판자 내림: " + (p == null ? "봇" : p.getName()));
        stunBot(pallet.center());
        Player k = killerPlayer();
        if (k != null && k.getWorld().equals(world) && flat(k.getLocation(), pallet.center()) <= 1.7 * 1.7) {
            stun(k, p);
            if (carried != null) {
                Survivor freed = survivors.get(carried);
                Player c = Bukkit.getPlayer(carried);
                release();
                freed.state = State.INJURED;
                if (c != null) {
                    c.setWalkSpeed(WALK);
                }
                broadcast(text(freed.name + " 님이 판자 덕분에 풀려났습니다", NamedTextColor.GREEN));
            }
            ctx.event("판자 기절: " + killerName);
        }
    }

    /** 원작처럼 판자에 맞은 살인마는 잠깐 아무것도 못 한다: 못 움직이고, 못 때리고, 고개가 젖혀진다. */
    private void stun(Player k, Player by) {
        int ticks = (int) Math.round(s.palletStunSeconds() * 20 * (killerHas(Perk.ENDURING) ? 0.5 : 1));
        stunFor(k, by, ticks);
    }

    private void stunFor(Player k, Player by, int ticks) {
        cancelSaw(k);
        stunUntil = now() + ticks;
        killerHoldKey = null;
        killerHoldTicks = 0;
        holds.remove(killer);
        k.setWalkSpeed(0f);
        k.setSprinting(false);
        k.setVelocity(new Vector());
        Location look = k.getLocation();
        look.setPitch(Math.max(-60f, look.getPitch() - 25f));
        look.setYaw(look.getYaw() + (ThreadLocalRandom.current().nextBoolean() ? 18f : -18f));
        k.teleport(look);
        k.showTitle(Title.title(text("기절", NamedTextColor.RED), text("판자에 맞았습니다", NamedTextColor.GRAY),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(ticks * 50L), Duration.ofMillis(200))));
        sound(k.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.6f, 0.6f);
        sound(k.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.6f, 0.7f);
        k.getWorld().spawnParticle(Particle.CRIT, k.getEyeLocation(), 25, 0.4, 0.3, 0.4, 0.2);
        if (by != null) {
            notice(by, text("살인마 기절!", NamedTextColor.GOLD));
            by.playSound(by, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.PLAYERS, 0.8f, 1.4f);
            score(by.getUniqueId(), BOLD, 1000);
        }
    }

    /** 원작의 버튼 안내처럼, 판자나 창틀 가까이 가면 스페이스로 무엇을 하는지 잠깐 알려 준다. */
    private void hint(Player p, Survivor v, int now) {
        UUID id = p.getUniqueId();
        if (!v.active() || checks.containsKey(id) || moves.containsKey(id) || hintAt.getOrDefault(id, 0) > now) {
            return;
        }
        Location at = p.getLocation();
        String what = null;
        for (Pallet pallet : pallets) {
            if (pallet.broken) {
                continue;
            }
            double d = flat(at, pallet.center());
            if (!pallet.down && d <= 1.8 * 1.8) {
                what = "판자 내리기";
                break;
            }
            if (pallet.down && d <= 1.6 * 1.6) {
                what = "판자 넘기";
                break;
            }
        }
        if (what == null) {
            for (Window window : windows) {
                if (flat(at, window.center()) <= 1.5 * 1.5 && Math.abs(at.getY() - window.sill.getY()) < 1.2) {
                    what = "창틀 넘기";
                    break;
                }
            }
        }
        if (what == null) {
            return;
        }
        notice(p, text("[스페이스] ", NamedTextColor.WHITE).append(text(what, NamedTextColor.GRAY)));
        hintAt.put(id, now + 30);
    }

    private void enterLocker(Player p, Survivor v, int index) {
        Locker locker = lockers.get(index);
        if (locker.hidden != null) {
            notice(p, text("이미 누가 있습니다", NamedTextColor.GRAY));
            return;
        }
        // 달려와서 급하게 들어가면 큰 소리 알림
        if (p.isSprinting()) {
            loudNoise(locker.block.clone().add(0.5, 0.5, 0.5));
        }
        locker.hidden = v.id;
        v.locker = index;
        if (v.innerReady && v.state == State.INJURED) {
            v.innerAt = now() + 200;
        }
        checks.remove(v.id);
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(locker.block.clone().add(0.5, 0, 0.5));
        p.setSpectatorTarget(locker.model);
        sound(locker.block, Sound.BLOCK_IRON_DOOR_CLOSE, 0.8f, 1.4f);
        notice(p, text("숨었습니다. 웅크리기로 나갑니다", NamedTextColor.GRAY));
    }

    private void leaveLocker(Survivor v, Player p) {
        if (v.locker < 0) {
            return;
        }
        Locker locker = lockers.get(v.locker);
        locker.hidden = null;
        v.locker = -1;
        if (p != null) {
            p.setSpectatorTarget(null);
            p.setGameMode(GameMode.ADVENTURE);
            p.teleport(locker.exit());
            sound(locker.block, Sound.BLOCK_IRON_DOOR_OPEN, 0.8f, 1.4f);
        }
    }

    /** 로커 안에서 웅크리면 관전이 풀리려 한다. 이를 막고 로커에서 내보낸다. */
    boolean onStopSpectating(Player p) {
        Survivor v = survivors.get(p.getUniqueId());
        if (ended || v == null || v.locker < 0) {
            return false;
        }
        ctx.runLater(() -> leaveLocker(v, Bukkit.getPlayer(v.id)), 1L);
        return true;
    }

    // ------------------------------------------------------------------ 행동

    /** 살인마가 부순 순간: 불꽃이 터지고 연기가 나며 발전기가 덜컹 흔들린다. */
    private void damaged(Spot g) {
        Location at = g.target().clone().add(0, 0.4, 0);
        world.spawnParticle(Particle.EXPLOSION, at, 1, 0, 0, 0, 0);
        world.spawnParticle(Particle.LAVA, at, 10, 0.5, 0.3, 0.3, 0);
        world.spawnParticle(Particle.ELECTRIC_SPARK, at, 40, 0.6, 0.4, 0.4, 0.3);
        world.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 0.4, 0), 25, 0.5, 0.4, 0.4, 0.03);
        sound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.6f);
        sound(at, Sound.BLOCK_ANVIL_LAND, 0.5f, 0.6f);
        // 흔들림: 몇 틱 동안 좌우로 기울였다가 원래대로
        float[] tilt = {6f, -5f, 4f, -3f, 2f, -1f, 0f};
        for (int i = 0; i < tilt.length; i++) {
            float degrees = tilt[i];
            ctx.runLater(() -> {
                if (g.model != null && g.model.isValid()) {
                    g.model.setInterpolationDelay(0);
                    g.model.setInterpolationDuration(2);
                    g.model.setTransformation(new org.bukkit.util.Transformation(
                            new org.joml.Vector3f(0, Math.abs(degrees) * 0.004f, 0),
                            new org.joml.Quaternionf().rotateY(g.yaw).rotateZ((float) Math.toRadians(degrees)),
                            new org.joml.Vector3f(1f), new org.joml.Quaternionf()));
                }
            }, 1L + i * 2L);
        }
    }

    /** 진행도가 줄어드는 동안: 가끔 불꽃이 튀고 배기관에서 검은 연기가 나며 덜덜거린다. */
    private void sputter(Spot g) {
        Location at = g.target().clone().add(0, 0.6, 0);
        world.spawnParticle(Particle.ELECTRIC_SPARK, at, 8, 0.5, 0.3, 0.3, 0.15);
        world.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 0.6, 0), 4, 0.2, 0.2, 0.2, 0.02);
        sound(at, Sound.BLOCK_FIRE_EXTINGUISH, 0.35f, 1.8f);
    }

    private static void animate(Spot g, String frame) {
        if (!frame.equals(g.frame)) {
            g.frame = frame;
            Models.set(g.model, frame);
        }
    }

    private void completeGenerator(Spot g) {
        g.progress = s.repairSeconds();
        g.done = true;
        doneCount++;
        animate(g, "generator_done");
        custom(g.center(), "gen.done", SoundCategory.BLOCKS, 4f, 1f);
        ctx.event("발전기 완료 " + doneCount + "/" + required);
        if (doneCount >= required && !powered) {
            powered = true;
            startNoed();
            for (Survivor v : survivors.values()) {
                Player p = Bukkit.getPlayer(v.id);
                if (p == null || !has(v.id, Perk.ADRENALINE)) {
                    continue;
                }
                if (v.state == State.DYING) {
                    v.state = State.INJURED;
                    p.setPose(Pose.STANDING, false);
                    p.setWalkSpeed(WALK);
                } else if (v.state == State.INJURED) {
                    v.state = State.HEALTHY;
                    v.mangled = false;
                } else if (!v.state.standing()) {
                    continue;
                }
                v.heal = 0;
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 100, 2, false, false));
                notice(p, text("아드레날린", NamedTextColor.GOLD));
            }
            // 전원이 들어온 탈출구 레버는 벽 너머로도 노랗게 보인다.
            for (Spot gate : gates) {
                if (gate.model != null) {
                    gate.model.setGlowColorOverride(Color.fromRGB(255, 200, 60));
                    gate.model.setGlowing(true);
                }
            }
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

    // 원작 기본 공격: 휘두르면 짧게 앞으로 덮치고(런지), 맞히면 피를 닦느라 멈췄다가 한동안 느리고,
    // 빗나가면 잠깐 느려진다.
    private static final int LUNGE = 9;
    private int lungeLeft;
    private Vector lungeDir;
    private int hitFreezeUntil;

    void onSwing(Player p) {
        if (!p.getUniqueId().equals(killer)) {
            return;
        }
        int now = now();
        // 우클릭(부수기, 시동) 중에 같이 일어나는 팔 휘두르기는 공격이 아니다
        if (now < killerReady || stunned() || sawBusy() || carried != null || lungeLeft > 0
                || moves.containsKey(killer) || p.isHandRaised() || using.getOrDefault(killer, false)) {
            return;
        }
        lungeDir = p.getLocation().getDirection().setY(0);
        if (lungeDir.lengthSquared() < 1e-4) {
            return;
        }
        lungeDir.normalize();
        lungeLeft = LUNGE;
        sound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
    }

    private void tickLunge(int now) {
        Player k = killerPlayer();
        if (hitFreezeUntil > 0 && now >= hitFreezeUntil) {
            hitFreezeUntil = 0;
            if (k != null && !stunned() && !sawBusy()) {
                k.setWalkSpeed(killerWalk());
            }
        }
        if (lungeLeft <= 0 || k == null) {
            return;
        }
        lungeLeft--;
        Vector v = lungeDir.clone().multiply(0.42);
        v.setY(Math.min(0, k.getVelocity().getY()));
        k.setVelocity(v);
        for (Survivor victim : survivors.values()) {
            org.bukkit.entity.LivingEntity p = bodyOf(victim);
            if (p == null || !chaseable(victim) || !p.getWorld().equals(k.getWorld())) {
                continue;
            }
            Vector to = p.getLocation().toVector().subtract(k.getLocation().toVector());
            double dy = Math.abs(to.getY());
            to.setY(0);
            if (to.lengthSquared() <= 2.3 * 2.3 && dy < 1.6 && k.hasLineOfSight(p)
                    && (to.lengthSquared() < 0.4 || to.clone().normalize().dot(lungeDir) > 0.55)) {
                lungeLeft = 0;
                if (p instanceof Player pp) {
                    hit(k, pp, victim);
                } else if (now >= killerReady && carried == null) {
                    killerLanded(k, now);
                    struckBot(victim, false);
                }
                return;
            }
        }
        if (lungeLeft == 0) {
            // 빗나감: 원작처럼 잠깐 느려지고 바로 다시 휘두를 수 없다
            killerReady = now + 30;
            k.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 3, false, false));
            sound(k.getLocation(), Sound.ENTITY_PLAYER_ATTACK_NODAMAGE, 1f, 0.6f);
        }
    }

    private void hit(Player attacker, Player victim, Survivor v) {
        int now = now();
        lungeLeft = 0;
        if (now < killerReady || carried != null || !v.active() || moves.containsKey(attacker.getUniqueId())) {
            return;
        }
        checks.remove(v.id);
        killerLanded(attacker, now);
        victim.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 1, false, false));
        sound(victim.getLocation(), Sound.ENTITY_PLAYER_HURT, 1.5f, 0.8f);
        flash(victim);
        if (killerHas(Perk.SLOPPY_BUTCHER)) {
            v.mangled = true;
        }
        if (v.state == State.HEALTHY && !exposed(v, now)) {
            v.state = State.INJURED;
            v.heal = 0;
            ctx.event("공격: " + v.name + " 부상");
        } else if (v.protectedUntil > now) {
            // 인내: 쓰러질 한 대를 버티는 대신 깊은 상처
            v.protectedUntil = 0;
            v.state = State.INJURED;
            deepWound(v, victim);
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

    /** 기본 공격이 맞았을 때 살인마 쪽: 쿨타임 동안 느려지고, 잠깐 멈춰 피를 닦고, 망치를 던졌다 받는다. */
    private void killerLanded(Player attacker, int now) {
        score(attacker.getUniqueId(), BRUT, 300);
        int cooldown = (int) Math.round(s.hitCooldown() * 20);
        killerReady = now + cooldown;
        attacker.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, cooldown, 2, false, false));
        killerMotion(attacker, "hammer_hit", cooldown);
        attacker.setWalkSpeed(0f);
        attacker.setVelocity(new Vector(0, Math.min(0, attacker.getVelocity().getY()), 0));
        hitFreezeUntil = now + 8;
    }

    private void pickUp(Player k, Player target, Survivor v) {
        if (carried != null || v.state != State.DYING || moriVictim != null) {
            return;
        }
        if (moriAllowed(v)) {
            startMori(k, v);
            return;
        }
        carry(k, target, v);
        k.setWalkSpeed(WALK);
        target.sendMessage(text("업혔습니다. 웅크리기를 여러 번 눌러 몸부림치세요.", NamedTextColor.YELLOW));
        ctx.event("업기: " + v.name);
    }

    /** 결정적인 일격 스킬 체크 결과. 성공하면 빠져나오고 업은 쪽이 5초 기절. */
    private void decisive(Player p, int grade) {
        Survivor v = survivors.get(p.getUniqueId());
        if (v == null || v.state != State.CARRIED) {
            return;
        }
        if (grade < 1) {
            notice(p, text("결정적인 일격 실패", NamedTextColor.RED));
            return;
        }
        v.dsUsed = true;
        org.bukkit.entity.LivingEntity by = carrier;
        release();
        v.state = State.INJURED;
        p.setWalkSpeed(WALK);
        if (by instanceof Player k) {
            stunFor(k, p, 100);
        } else if (by != null && by.equals(bot)) {
            botStunUntil = now() + 100;
            bot.setAI(false);
        }
        broadcast(text(v.name + " 님이 결정적인 일격으로 빠져나왔습니다", NamedTextColor.GOLD));
    }

    /** 원작처럼 쓰러진 생존자를 어깨에 걸쳐 멘다. */
    private void carry(org.bukkit.entity.LivingEntity by, Player target, Survivor v) {
        v.state = State.CARRIED;
        v.wiggles = 0;
        v.wiggleTime = 0;
        carried = v.id;
        carrier = by;
        hang(target);
        target.setPose(Pose.SWIMMING, true);
        sound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 0.6f);
        if (has(v.id, Perk.DECISIVE_STRIKE) && !v.dsUsed && now() < v.dsUntil) {
            int zone = ThreadLocalRandom.current().nextInt(8, 20);
            checks.put(v.id, new SkillCheck("ds", now() + 20, zone, CELLS));
            target.playSound(target, "blockdead:skill.warn", SoundCategory.PLAYERS, 1f, 1f);
        }
        target.sendMessage(text("업혔습니다. 웅크리기를 여러 번 눌러 몸부림치세요.", NamedTextColor.YELLOW));
        ctx.event("업기: " + v.name);
    }

    /** 업힌 생존자를 매 틱 업은 쪽 오른 어깨 위에 둔다. 몸은 어깨를 가로지른다. */
    private void tickCarry() {
        if (carried == null) {
            return;
        }
        org.bukkit.entity.LivingEntity c = bodyOf(survivors.get(carried));
        if (c == null || carrier == null || !carrier.isValid()) {
            return;
        }
        Location at = carrier.getLocation();
        double yaw = Math.toRadians(at.getYaw());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = -Math.cos(yaw);
        double rz = -Math.sin(yaw);
        double height = carrier.getHeight() * 0.78;
        Location shoulder = at.clone().add(rx * 0.3 - fx * 0.15, height - 0.3, rz * 0.3 - fz * 0.15);
        shoulder.setYaw(at.getYaw() + 90f);
        shoulder.setPitch(0f);
        if (c.getLocation().distanceSquared(shoulder) > 0.0025 || Math.abs(c.getLocation().getYaw() - shoulder.getYaw()) > 2) {
            c.teleport(shoulder);
        }
        c.setFallDistance(0);
    }

    private void tryHook(Player k) {
        int best = nearestHook(k);
        if (best < 0 || carried == null) {
            notice(k, text("갈고리 가까이에서 우클릭하세요", NamedTextColor.GRAY));
            return;
        }
        hookCarried(best);
    }

    /** 업힌 생존자를 갈고리에 건다 (살인마와 봇 공통). */
    private void hookCarried(int index) {
        Survivor bv = survivors.get(carried);
        if (bv != null && bv.bot != null) {
            hookBot(index, bv);
            return;
        }
        Player target = Bukkit.getPlayer(carried);
        Survivor v = survivors.get(carried);
        if (target == null || v == null) {
            return;
        }
        release();
        v.hookStage++;
        v.state = State.HOOKED;
        hookCount++;
        v.hook = index;
        v.rescue = 0;
        v.selfTries = 0;
        v.stageLeft = s.hookPhase();
        Location spot = hookSpot(index);
        hang(target);
        target.setPose(Pose.STANDING, false);
        target.teleport(spot);
        addModifier(target, "jump_strength", jumpKey, -10);
        // 원작처럼 갈고리에 걸린 동료는 벽 너머로도 빨갛게 보인다.
        glow(target);
        Location shoulder = spot.clone().add(0, 1.4, 0);
        sound(shoulder, Sound.ITEM_TRIDENT_HIT, 1.5f, 0.6f);
        sound(shoulder, Sound.ENTITY_PLAYER_HURT, 1.5f, 0.7f);
        world.spawnParticle(Particle.DUST, shoulder, 30, 0.2, 0.2, 0.2, 0,
                new Particle.DustOptions(Color.fromRGB(140, 0, 0), 1.4f));
        ctx.event("갈고리: " + v.name + " " + v.hookStage + "번째");
        score(killer, SAC, 500);
        Player hooker = killerPlayer();
        if (hooker != null) {
            if (killerHas(Perk.BBQ)) {
                for (Survivor other : survivors.values()) {
                    Player op = Bukkit.getPlayer(other.id);
                    if (op != null && other.state.alive() && !other.id.equals(v.id)
                            && op.getLocation().distanceSquared(hooker.getLocation()) > 40 * 40) {
                        aura(hooker, op, 80, Color.fromRGB(220, 30, 30));
                    }
                }
            }
            if (killerHas(Perk.POP)) {
                popUntil = now() + 20 * 45;
            }
        }
        if (v.hookStage > 2) {
            broadcast(text(v.name + " 님이 세 번째로 걸렸습니다", NamedTextColor.DARK_RED));
            sacrifice(v, target);
            return;
        }
        if (v.hookStage == 2) {
            enterStruggle(v, target);
        } else {
            target.sendMessage(text("갈고리 1단계: 동료를 기다리세요. 스페이스로 혼자 빠져나오기를 시도할 수 있습니다 (4%, 3번).",
                    NamedTextColor.GRAY));
        }
        broadcast(text(v.name + " 님이 갈고리에 걸렸습니다 (" + v.hookStage + "단계)", NamedTextColor.RED));
    }

    /** 2단계: 엔티티의 다리가 내려온다. 스페이스를 계속 눌러 버텨야 한다. */
    private void enterStruggle(Survivor v, Player p) {
        v.hookStage = 2;
        v.struggleFails = 0;
        v.stageLeft = s.hookPhase();
        v.lastStruggle = now() + 30;
        Location spot = hookSpot(v.hook);
        Location above = spot.clone().add(0, 3.2, 0);
        removeLegs(v);
        v.legs = new EntityLegs(ctx, spot.clone().add(0, 1.25, 0), spot.getYaw());
        v.legsAt = now();
        sound(above, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.8f, 0.6f);
        sound(above, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f, 0.5f);
        if (p != null) {
            p.showTitle(Title.title(text("버티세요", NamedTextColor.RED), text("스킬 체크를 놓치지 마세요", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1500), Duration.ofMillis(300))));
        }
    }

    /**
     * 희생 연출 (원작처럼): 다리가 뒤로 젖혀졌다가 정면 다리가 가슴을 꿰뚫고, 나머지도 몸을 찌른다.
     * 몸이 떨리다가 다리가 어둠 속으로 끌고 들어가며 사라진다. 사람은 떠오르지 않는다.
     */
    private void tickSacrifice(Survivor v, org.bukkit.entity.LivingEntity p, Location spot, int t) {
        Location chest = spot.clone().add(0, 1.25, 0);
        EntityLegs legs = v.legs;
        if (legs != null && legs.valid()) {
            if (t == 0) {
                for (int i = 0; i < legs.count(); i++) {
                    legs.place(i, 2.1f, 0.1f, 10);
                }
            } else if (t == 12) {
                legs.place(0, -0.55f, 0, 2);
                sound(chest, Sound.ITEM_TRIDENT_HIT, 1.6f, 0.5f);
                sound(chest, Sound.ENTITY_PLAYER_HURT, 1.6f, 0.6f);
            } else if (t == 15 || t == 17 || t == 19) {
                int i = (t - 13) / 2;
                legs.place(i, -0.3f, 0, 2);
                sound(chest, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.2f, 0.5f);
            } else if (t > 19 && t < 44 && t % 3 == 0) {
                for (int i = 0; i < legs.count(); i++) {
                    legs.place(i, i == 0 ? -0.55f : -0.3f, 0.08f, 3);
                }
            } else if (t == 44) {
                for (int i = 0; i < legs.count(); i++) {
                    legs.place(i, 4.5f, 0, 6);
                }
                sound(chest, Sound.ENTITY_WARDEN_DIG, 1.5f, 0.7f);
            }
        }
        if (t >= 12 && t < 44) {
            // 꿰뚫린 채 떨린다
            Location shake = spot.clone().add((Math.random() - 0.5) * 0.06, 0, (Math.random() - 0.5) * 0.06);
            shake.setPitch(p.getLocation().getPitch());
            shake.setYaw(p.getLocation().getYaw());
            p.teleport(shake);
            if (t % 2 == 0) {
                world.spawnParticle(Particle.BLOCK, chest, 6, 0.15, 0.2, 0.15, 0, Material.REDSTONE_BLOCK.createBlockData());
            }
        }
        if (t == 12) {
            world.spawnParticle(Particle.BLOCK, chest, 40, 0.2, 0.3, 0.2, 0, Material.REDSTONE_BLOCK.createBlockData());
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0, false, false));
        }
        if (t >= 40) {
            world.spawnParticle(Particle.LARGE_SMOKE, chest, 10, 0.3, 0.6, 0.3, 0.02);
        }
        if (t == 44) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0, false, false));
            world.spawnParticle(Particle.SQUID_INK, chest, 40, 0.3, 0.7, 0.3, 0.05);
        }
        if (t >= 50) {
            int hook = v.hook;
            removeLegs(v);
            if (!basementHook(hook)) {
                brokenHooks.add(hook);
                hookRepairAt.put(hook, now() + 20 * 60);
                Models.set(hookModels.get(hook), "hook_broken");
                sound(hooks.get(hook), Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1.5f, 0.6f);
            }
            v.sacrificeAt = 0;
            v.hook = -1;
            die(v, "희생");
        }
    }

    private static float wrap(float degrees) {
        float d = degrees % 360f;
        if (d > 180f) {
            d -= 360f;
        } else if (d < -180f) {
            d += 360f;
        }
        return d;
    }

    /** 3단계: 엔티티가 끌고 간다. 갈고리는 부서진다. */
    private void sacrifice(Survivor v, org.bukkit.entity.LivingEntity p) {
        v.sacrificeAt = now();
        if (v.legs == null || !v.legs.valid()) {
            Location spot = hookSpot(v.hook);
            v.legs = new EntityLegs(ctx, spot.clone().add(0, 1.25, 0), spot.getYaw());
            v.legsAt = now();
        }
        Location where = p != null ? p.getLocation() : hookSpot(v.hook);
        if (p != null) {
            p.setVelocity(new Vector());
            if (p instanceof Player pp) {
                unglow(pp);
            }
        }
        sound(where, Sound.ENTITY_WARDEN_ROAR, 1.2f, 0.6f);
        sound(where, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 1f, 0.5f);
    }

    private void unhook(Survivor v, Player p, Player rescuer) {
        String by = rescuer == null ? null : rescuer.getName();
        v.state = State.INJURED;
        v.heal = 0;
        v.rescue = 0;
        removeLegs(v);
        v.hook = -1;
        unhang(p);
        removeModifier(p, "jump_strength", jumpKey);
        unglow(p);
        p.setWalkSpeed(WALK);
        p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 1, false, false));
        // 원작처럼 구출 직후 잠깐 보호. 빌린 시간이면 10초
        // 원작 구출 보호: 30초 동안 한 번 맞아도 버티고 10% 빨라진다. 발전기를 고치거나 치료하면 바로 끝난다.
        v.protectedUntil = now() + UNHOOK_PROTECTION
                + (rescuer != null && has(rescuer.getUniqueId(), Perk.BORROWED_TIME) ? 200 : 0);
        v.dsUntil = now() + 20 * 60;
        sound(p.getLocation(), Sound.ENTITY_PLAYER_HURT, 1f, 1.1f);
        broadcast(text(by == null ? v.name + " 님이 혼자 빠져나왔습니다" : by + " 님이 " + v.name + " 님을 구출했습니다",
                NamedTextColor.GREEN));
        ctx.event("구출: " + v.name);
        if (rescuer != null) {
            score(rescuer.getUniqueId(), ALT, 1500);
        }
    }

    private static void removeLegs(Survivor v) {
        if (v.legs != null) {
            v.legs.remove();
            v.legs = null;
        }
    }

    private void release() {
        Player k = killerPlayer();
        Survivor carriedBot = carried == null ? null : survivors.get(carried);
        if (carriedBot != null && carriedBot.bot != null && carriedBot.bot.body != null && carriedBot.bot.body.isValid()) {
            org.bukkit.entity.LivingEntity body = carriedBot.bot.body;
            body.setPose(Pose.STANDING, false);
            if (carrier != null && carrier.isValid()) {
                Location at = carrier.getLocation();
                double yaw = Math.toRadians(at.getYaw());
                body.teleport(at.clone().add(-Math.cos(yaw) * 0.9, 0, -Math.sin(yaw) * 0.9));
            }
            carriedBot.bot.path.clear();
        }
        Player c = carried == null ? null : Bukkit.getPlayer(carried);
        if (c != null) {
            unhang(c);
            c.setPose(Pose.STANDING, false);
            if (carrier != null && carrier.isValid()) {
                Location at = carrier.getLocation();
                double yaw = Math.toRadians(at.getYaw());
                Location down = at.clone().add(-Math.cos(yaw) * 0.9, 0, -Math.sin(yaw) * 0.9);
                down.setYaw(c.getLocation().getYaw());
                c.teleport(down);
            }
        }
        carried = null;
        carrier = null;
        if (k != null) {
            k.setWalkSpeed(killerWalk());
        }
    }

    private void die(Survivor v, String reason) {
        if (v.id.equals(carried)) {
            release();
        }
        Player p = Bukkit.getPlayer(v.id);
        if (v.locker >= 0) {
            lockers.get(v.locker).hidden = null;
            v.locker = -1;
            if (p != null) {
                p.setSpectatorTarget(null);
            }
        }
        v.state = State.DEAD;
        checks.remove(v.id);
        if (v.bot != null) {
            removeBotBody(v);
        }
        if (p != null) {
            unglow(p);
            clearEffects(p);
            p.setGameMode(GameMode.SPECTATOR);
            p.showTitle(Title.title(text("사망", NamedTextColor.DARK_RED), text(reason, NamedTextColor.GRAY)));
            sound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.2f);
        }
        broadcast(text(v.name + " 님이 사망했습니다 (" + reason + ")", NamedTextColor.DARK_RED));
        if ("희생".equals(reason) || "처형".equals(reason)) {
            score(killer, SAC, "처형".equals(reason) ? 1500 : 1000);
        }
        ctx.event("사망: " + v.name + " " + reason);
    }

    /** 2단계 엔티티 다리: 내려와서 가슴 앞에서 꿈틀대며 찌를 틈을 노린다. 뿌리는 검은 안개 속. */
    private void animateLegs(Survivor v, Location spot, int now) {
        if (v.legs != null && v.legs.valid() && now % 4 == 0) {
            int since = now - v.legsAt;
            float down = Math.max(0f, 1f - since / 30f);
            float danger = 1f - (float) Math.max(0, Math.min(1, v.stageLeft / s.hookPhase()));
            for (int i = 0; i < v.legs.count(); i++) {
                float sway = (float) Math.sin(now * 0.21 + v.legs.phase(i)) * 0.22f;
                float reach = 1.05f - danger * 0.35f + sway * 0.7f + down * 1.6f;
                v.legs.place(i, reach, 0.18f, 4);
            }
            // 다리 뿌리는 검은 안개 속에서 나온다 (허공에 떠 보이지 않게)
            for (int i = 0; i < v.legs.count(); i++) {
                Location root = v.legs.base(i);
                world.spawnParticle(Particle.LARGE_SMOKE, root, 3, 0.25, 0.25, 0.25, 0.005);
                world.spawnParticle(Particle.SQUID_INK, root, 2, 0.2, 0.2, 0.2, 0.01);
            }
            if (now % 60 == 0) {
                sound(spot, Sound.ENTITY_SPIDER_AMBIENT, 0.9f, 0.5f);
            }
        }
    }




    // ------------------------------------------------------------------ 3차: 점수, 처형

    // 점수 분류 (원작 블러드포인트): 생존자 목표/생존/이타심/대담함, 살인마 잔혹함/교활함/사냥/희생
    private static final int OBJ = 0, SURV = 1, ALT = 2, BOLD = 3;
    private static final int BRUT = 0, DEV = 1, HUNT = 2, SAC = 3;
    private static final String[] SURVIVOR_CATS = {"목표", "생존", "이타심", "대담함"};
    private static final String[] KILLER_CATS = {"잔혹함", "교활함", "사냥", "희생"};
    private final Map<UUID, double[]> points = new HashMap<>();

    private void score(UUID id, int category, double amount) {
        if (id == null || ended) {
            return;
        }
        double[] p = points.computeIfAbsent(id, k -> new double[4]);
        // 원작처럼 분류마다 8000 까지
        p[category] = Math.min(8000, p[category] + amount);
    }

    private String scoreLine(UUID id, boolean killerSide) {
        double[] p = points.getOrDefault(id, new double[4]);
        String[] names = killerSide ? KILLER_CATS : SURVIVOR_CATS;
        StringBuilder b = new StringBuilder();
        long total = 0;
        for (int i = 0; i < 4; i++) {
            long v = Math.round(p[i]);
            total += v;
            b.append(names[i]).append(' ').append(v).append(i < 3 ? " · " : "");
        }
        return b.append(" = ").append(total).append(" BP").toString();
    }

    private UUID moriVictim;
    private int moriAt;

    /** 원작 처형: 마지막 갈고리(세 번째에 걸리면 죽는) 상태이거나 마지막 남은 생존자가 쓰러져 있으면 직접 처형한다. */
    private boolean moriAllowed(Survivor v) {
        if (v.state != State.DYING) {
            return false;
        }
        long alive = survivors.values().stream().filter(x -> x.state.alive()).count();
        return v.hookStage >= 2 || (alive == 1 && survivors.size() > 1);
    }

    private void startMori(Player k, Survivor v) {
        moriVictim = v.id;
        moriAt = now();
        k.setWalkSpeed(0f);
        k.setVelocity(new Vector());
        cancelSaw(k);
        customOn(k, "power.saw_rev", 2.5f, 0.9f);
        k.showTitle(Title.title(Component.empty(), text("처형", NamedTextColor.DARK_RED),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(2000), Duration.ofMillis(300))));
        Player p = Bukkit.getPlayer(v.id);
        if (p != null) {
            p.showTitle(Title.title(text("처형", NamedTextColor.DARK_RED), Component.empty()));
        }
        broadcast(text(killerName + " 님이 " + v.name + " 님을 처형합니다", NamedTextColor.DARK_RED));
    }

    /** 처형 연출: 전기톱 시동 → 내리그어 피 → 쓰러진다 (2.5초). 그동안 살인마는 움직이지 못한다. */
    private void tickMori(int now) {
        if (moriVictim == null) {
            return;
        }
        Survivor v = survivors.get(moriVictim);
        Player k = killerPlayer();
        org.bukkit.entity.LivingEntity body = bodyOf(v);
        if (v == null || k == null || body == null || v.state != State.DYING) {
            moriVictim = null;
            if (k != null) {
                k.setWalkSpeed(killerWalk());
            }
            return;
        }
        int t = now - moriAt;
        k.setVelocity(new Vector(0, Math.min(0, k.getVelocity().getY()), 0));
        Location chest = body.getLocation().add(0, 0.4, 0);
        if (t == 20) {
            stopSawSounds();
            customOn(k, "power.saw_run", 2.5f, 1f);
            killerMotion(k, "saw_hit", 30);
        }
        if (t >= 20 && t < 46 && t % 2 == 0) {
            world.spawnParticle(Particle.BLOCK, chest, 12, 0.25, 0.2, 0.25, 0, Material.REDSTONE_BLOCK.createBlockData());
            world.spawnParticle(Particle.DUST, chest, 10, 0.3, 0.2, 0.3, 0, new Particle.DustOptions(Color.fromRGB(150, 0, 0), 1.6f));
            if (t % 6 == 0) {
                sound(chest, Sound.ENTITY_PLAYER_HURT, 1.4f, 0.6f);
            }
        }
        if (t >= 50) {
            stopSawSounds();
            customOn(k, "power.saw_hit", 2f, 0.9f);
            moriVictim = null;
            k.setWalkSpeed(killerWalk());
            die(v, "처형");
        }
    }

    // ------------------------------------------------------------------ 2차: 상태 이상, 토템, 상자와 아이템, 해치

    enum Item {
        FLASHLIGHT("flashlight", "손전등", 8), MEDKIT("medkit", "구급상자", 24), TOOLBOX("toolbox", "공구상자", 16),
        KEY("broken_key", "부서진 열쇠", 1);

        final String model;
        final String label;
        final double charges;

        Item(String model, String label, double charges) {
            this.model = model;
            this.label = label;
            this.charges = charges;
        }
    }

    static final class Totem {
        final Location at;
        boolean hex;
        boolean broken;
        boolean noed;
        ItemDisplay model;
        double cleanse;

        Totem(Location at) {
            this.at = at;
        }
    }

    static final class Chest {
        final Location at;
        boolean opened;
        ItemDisplay model;
        double search;

        Chest(Location at) {
            this.at = at;
        }
    }

    private static final double DEEP_WOUND_SECONDS = 20;
    private static final double MEND_SECONDS = 10;
    private static final double CLEANSE_SECONDS = 14;
    private static final double CHEST_SECONDS = 10;
    private final List<Totem> totems = new ArrayList<>();
    private final List<Chest> chests = new ArrayList<>();
    private Location hatchAt;
    private ItemDisplay hatchModel;
    private boolean hatchOpen;
    private boolean hatchClosed;
    private boolean noedActive;

    private static boolean exposed(Survivor v, int now) {
        return now < v.exposedUntil;
    }

    private boolean ruinActive() {
        if (!killerHas(Perk.HEX_RUIN)) {
            return false;
        }
        for (Totem t : totems) {
            if (t.hex && !t.noed && !t.broken) {
                return true;
            }
        }
        return false;
    }

    /** 인내로 버틴 한 대: 20초 안에 상처를 꿰매지 않으면 쓰러진다. */
    private void deepWound(Survivor v, Player p) {
        v.deepWound = DEEP_WOUND_SECONDS;
        v.mend = 0;
        if (p != null) {
            notice(p, text("깊은 상처! 웅크리고 가만히 있어 꿰매세요 (20초)", NamedTextColor.RED));
        }
    }

    /** 경기 시작 때 토템 5개, 상자 3개, 해치를 서로 떨어진 빈 자리에 둔다. */
    private void placeProps() {
        List<Location> avoid = new ArrayList<>();
        gens.forEach(g -> avoid.add(g.block));
        hooks.forEach(avoid::add);
        avoid.addAll(arena.locations(Arena.Kind.SURVIVOR));
        avoid.addAll(arena.locations(Arena.Kind.KILLER));
        List<Location> spots = sampleSpots(9, 12, avoid);
        Collections.shuffle(spots);
        int i = 0;
        for (; i < Math.min(5, spots.size()); i++) {
            Totem t = new Totem(spots.get(i));
            change(t.at, Material.BARRIER);
            t.model = Models.spawn(ctx, t.at.clone().add(0.5, 0.5, 0.5), "totem",
                    (float) ThreadLocalRandom.current().nextDouble(Math.PI * 2), 1f);
            totems.add(t);
        }
        for (; i < Math.min(8, spots.size()); i++) {
            Chest c = new Chest(spots.get(i));
            change(c.at, Material.BARRIER);
            c.model = Models.spawn(ctx, c.at.clone().add(0.5, 0.5, 0.5), "chest",
                    (float) (Math.round(ThreadLocalRandom.current().nextDouble(4)) * Math.PI / 2), 1f);
            chests.add(c);
        }
        if (i < spots.size()) {
            hatchAt = spots.get(i);
            hatchModel = Models.spawn(ctx, hatchAt.clone().add(0.5, 0.5, 0.5), "hatch", 0f, 1f);
        }
        if (killerHas(Perk.HEX_RUIN) && !totems.isEmpty()) {
            Totem t = totems.get(0);
            t.hex = true;
            Models.set(t.model, "totem_hex");
        }
        ctx.debug("소품: 토템 " + totems.size() + " 상자 " + chests.size() + " 해치 " + (hatchAt != null));
    }

    /** 맵 안에서 사람이 설 수 있고 둘레가 트인 자리를 서로 minDist 이상 떨어지게 고른다. */
    private List<Location> sampleSpots(int count, double minDist, List<Location> avoid) {
        List<Location> all = new ArrayList<>(avoid);
        all.addAll(arena.locations(Arena.Kind.PALLET));
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (Location l : all) {
            minX = Math.min(minX, l.getX());
            maxX = Math.max(maxX, l.getX());
            minZ = Math.min(minZ, l.getZ());
            maxZ = Math.max(maxZ, l.getZ());
        }
        int baseY = arenaCenter == null ? 65 : arenaCenter.getBlockY();
        List<Location> out = new ArrayList<>();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int tries = 0; tries < 600 && out.size() < count && minX < maxX; tries++) {
            int x = (int) rnd.nextDouble(minX, maxX);
            int z = (int) rnd.nextDouble(minZ, maxZ);
            Integer y = null;
            for (int dy = 4; dy >= -6; dy--) {
                if (BotNav.standable(world, x, baseY + dy, z)) {
                    y = baseY + dy;
                    break;
                }
            }
            if (y == null) {
                continue;
            }
            int open = 0;
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                if (BotNav.standable(world, x + d[0], y, z + d[1])) {
                    open++;
                }
            }
            if (open < 3) {
                continue;
            }
            Location at = new Location(world, x, y, z);
            boolean far = true;
            for (Location o : out) {
                far &= o.distanceSquared(at) >= minDist * minDist;
            }
            for (Location o : avoid) {
                far &= !o.getWorld().equals(world) || flat(o, at) >= 4 * 4;
            }
            if (far) {
                out.add(at);
            }
        }
        return out;
    }

    private void startNoed() {
        if (!killerHas(Perk.HEX_NOED)) {
            return;
        }
        List<Totem> dull = new ArrayList<>();
        for (Totem t : totems) {
            if (!t.broken && !t.hex) {
                dull.add(t);
            }
        }
        if (dull.isEmpty()) {
            return;
        }
        Totem t = dull.get(ThreadLocalRandom.current().nextInt(dull.size()));
        t.hex = true;
        t.noed = true;
        noedActive = true;
        Models.set(t.model, "totem_hex");
        sound(t.at, Sound.ENTITY_WITHER_AMBIENT, 1.5f, 0.6f);
        Player k = killerPlayer();
        if (k != null) {
            k.setWalkSpeed(killerWalk());
        }
        for (Survivor v : survivors.values()) {
            Player p = Bukkit.getPlayer(v.id);
            if (p != null && v.state.alive()) {
                p.showTitle(Title.title(Component.empty(), text("노출: 한 대만 맞아도 쓰러집니다", NamedTextColor.RED)));
            }
        }
    }

    private void tickProps(int now) {
        // 토템 정화
        for (int i = 0; i < totems.size(); i++) {
            Totem t = totems.get(i);
            if (t.broken) {
                continue;
            }
            if (t.hex && now % 4 == 0) {
                world.spawnParticle(t.noed ? Particle.SOUL_FIRE_FLAME : Particle.SMALL_FLAME,
                        t.at.clone().add(0.5, 0.4, 0.5), 2, 0.35, 0.1, 0.35, 0.005);
            }
            List<Player> cleansers = holders("totem:" + i, null);
            if (cleansers.isEmpty()) {
                continue;
            }
            t.cleanse += DT;
            cleansers.forEach(this::conspicuous);
            if (now % 10 == 0) {
                sound(t.at, Sound.ENTITY_SKELETON_STEP, 0.7f, 0.6f);
            }
            if (t.cleanse >= CLEANSE_SECONDS) {
                breakTotem(t, cleansers.get(0));
            }
        }
        // 상자 뒤지기
        for (int i = 0; i < chests.size(); i++) {
            Chest c = chests.get(i);
            if (c.opened) {
                continue;
            }
            List<Player> searchers = holders("chest:" + i, null);
            if (searchers.isEmpty()) {
                continue;
            }
            c.search += DT;
            if (now % 12 == 0) {
                sound(c.at, Sound.BLOCK_CHEST_LOCKED, 0.5f, 0.7f);
            }
            if (c.search >= CHEST_SECONDS) {
                c.opened = true;
                Models.set(c.model, "chest_open");
                sound(c.at, Sound.BLOCK_CHEST_OPEN, 1f, 0.8f);
                Player p = searchers.get(0);
                Survivor v = survivors.get(p.getUniqueId());
                if (v != null) {
                    int roll = ThreadLocalRandom.current().nextInt(100);
                    Item item = roll < 30 ? Item.FLASHLIGHT : roll < 60 ? Item.MEDKIT : roll < 90 ? Item.TOOLBOX : Item.KEY;
                    giveItem(v, p, item);
                    score(v.id, OBJ, 250);
                }
            }
        }
        // 해치: 살아 있는 생존자가 한 명만 남으면 열린다
        if (hatchAt != null && !hatchOpen && !hatchClosed) {
            long alive = survivors.values().stream().filter(x -> x.state.alive()).count();
            if (alive == 1 && survivors.size() > 1) {
                openHatch();
            }
        }
        if (hatchOpen && now % 10 == 0) {
            world.spawnParticle(Particle.SQUID_INK, hatchAt.clone().add(0.5, 0.3, 0.5), 3, 0.4, 0.05, 0.4, 0.01);
            if (now % 40 == 0) {
                sound(hatchAt, Sound.ITEM_ELYTRA_FLYING, 0.25f, 0.5f);
            }
        }
        // 생존자 상태: 노출(피할 수 없는 죽음), 깊은 상처, 내면의 힘, 아이템
        for (Survivor v : survivors.values()) {
            if (noedActive) {
                v.exposedUntil = now + 40;
            }
            Player p = Bukkit.getPlayer(v.id);
            if (v.deepWound > 0 && v.active() && p != null) {
                boolean still = p.isSneaking() && p.getVelocity().clone().setY(0).lengthSquared() < 0.002
                        && active(holds.get(v.id), now) == null;
                if (still) {
                    v.mend += DT;
                    if (v.mend >= MEND_SECONDS) {
                        v.deepWound = 0;
                        v.mend = 0;
                        notice(p, text("상처를 꿰맸습니다", NamedTextColor.GREEN));
                    }
                } else {
                    v.mend = 0;
                    if (!v.id.equals(chased)) {
                        v.deepWound -= DT;
                    }
                    if (v.deepWound <= 0) {
                        v.deepWound = 0;
                        down(p, v);
                        ctx.event("깊은 상처: " + v.name + " 빈사");
                    }
                }
            }
            if (v.innerAt > 0 && now >= v.innerAt) {
                v.innerAt = 0;
                if (v.locker >= 0 && v.state == State.INJURED) {
                    v.innerReady = false;
                    v.state = State.HEALTHY;
                    v.mangled = false;
                    v.heal = 0;
                    if (p != null) {
                        notice(p, text("내면의 힘: 치료되었습니다", NamedTextColor.GREEN));
                    }
                }
            }
            tickItem(v, p, now);
        }
    }

    /** 눈에 띄는 행동(수리, 정화 등)을 하면 구출 보호가 끝난다. */
    private void conspicuous(Player p) {
        Survivor v = survivors.get(p.getUniqueId());
        if (v != null && v.protectedUntil > now()) {
            v.protectedUntil = 0;
            notice(p, text("구출 보호가 끝났습니다", NamedTextColor.GRAY));
        }
    }

    private void breakTotem(Totem t, Player by) {
        breakTotem(t, survivors.get(by.getUniqueId()), by);
    }

    private void breakTotem(Totem t, Survivor v, Player by) {
        t.broken = true;
        Models.set(t.model, "totem_broken");
        unchange(t.at);
        sound(t.at, Sound.ENTITY_SKELETON_DEATH, 1.2f, 0.6f);
        world.spawnParticle(Particle.LARGE_SMOKE, t.at.clone().add(0.5, 0.6, 0.5), 20, 0.3, 0.4, 0.3, 0.02);
        if (v != null && by != null && has(v.id, Perk.INNER_STRENGTH)) {
            v.innerReady = true;
            notice(by, text("내면의 힘: 다쳤을 때 로커에 10초 숨으면 치료됩니다", NamedTextColor.AQUA));
        }
        if (t.hex) {
            t.hex = false;
            if (t.noed) {
                t.noed = false;
                noedActive = false;
                for (Survivor o : survivors.values()) {
                    o.exposedUntil = 0;
                }
                Player k = killerPlayer();
                if (k != null) {
                    k.setWalkSpeed(killerWalk());
                }
                broadcast(text("저주 토템이 정화되었습니다: 피할 수 없는 죽음이 풀렸습니다", NamedTextColor.AQUA));
            } else {
                broadcast(text("저주 토템이 정화되었습니다: 폐허가 풀렸습니다", NamedTextColor.AQUA));
            }
        } else if (by != null) {
            notice(by, text("토템을 정화했습니다", NamedTextColor.GRAY));
        }
        if (v != null) {
            ctx.event("토템 정화: " + v.name);
            score(v.id, OBJ, 1000);
        }
    }

    private void giveItem(Survivor v, Player p, Item item) {
        v.item = item;
        v.charges = item.charges;
        v.lightOn = false;
        p.getInventory().setItemInOffHand(itemStack(item, v.charges));
        notice(p, text(item.label + "을(를) 찾았습니다. F 로 사용", NamedTextColor.GOLD));
        p.playSound(p, Sound.ITEM_ARMOR_EQUIP_GENERIC, SoundCategory.PLAYERS, 1f, 1f);
    }

    private static org.bukkit.inventory.ItemStack itemStack(Item item, double charges) {
        org.bukkit.inventory.ItemStack stack = Models.tool(item.model, item.label, false);
        int max = (int) Math.round(item.charges * 10);
        stack.setData(io.papermc.paper.datacomponent.DataComponentTypes.MAX_DAMAGE, Math.max(1, max));
        stack.setData(io.papermc.paper.datacomponent.DataComponentTypes.DAMAGE,
                Math.max(0, Math.min(max - 1, max - (int) Math.round(charges * 10))));
        return stack;
    }

    /** F (손 바꾸기) 로 아이템을 쓴다. */
    void useItem(Player p) {
        Survivor v = survivors.get(p.getUniqueId());
        if (v == null || !v.active() || v.item == null) {
            return;
        }
        switch (v.item) {
            case FLASHLIGHT -> {
                v.lightOn = !v.lightOn;
                p.playSound(p, Sound.BLOCK_LEVER_CLICK, SoundCategory.PLAYERS, 1f, v.lightOn ? 1.4f : 0.9f);
            }
            case MEDKIT -> notice(p, text("다쳤을 때 웅크리고 가만히 있으면 구급상자로 치료합니다", NamedTextColor.GRAY));
            case TOOLBOX -> notice(p, text("들고 발전기를 고치면 50% 빨라집니다", NamedTextColor.GRAY));
            case KEY -> {
                if (hatchAt != null && !hatchOpen && !hatchClosed && doneCount >= 2
                        && p.getLocation().distanceSquared(hatchAt.clone().add(0.5, 0, 0.5)) <= 3 * 3) {
                    openHatch();
                    v.item = null;
                    p.getInventory().setItemInOffHand(null);
                    broadcast(text(v.name + " 님이 열쇠로 해치를 열었습니다", NamedTextColor.GOLD));
                } else {
                    notice(p, text("해치 가까이에서 쓸 수 있습니다 (발전기 2개 이상 수리 후)", NamedTextColor.GRAY));
                }
            }
        }
    }

    private void tickItem(Survivor v, Player p, int now) {
        if (v.item == null || p == null) {
            return;
        }
        if (v.item == Item.FLASHLIGHT && v.lightOn) {
            if (!v.active() || v.charges <= 0) {
                v.lightOn = false;
            } else {
                v.charges -= DT;
                Location eye = p.getEyeLocation();
                Vector dir = eye.getDirection();
                if (now % 2 == 0) {
                    for (double d = 1; d <= 7; d += 1.5) {
                        world.spawnParticle(Particle.END_ROD, eye.clone().add(dir.clone().multiply(d)), 1, 0.05, 0.05, 0.05, 0);
                    }
                }
                // 살인마 얼굴에 0.6초 비추면 실명 (업고 있으면 떨어뜨린다)
                Player k = killerPlayer();
                boolean onFace = false;
                if (k != null && k.getWorld().equals(world)) {
                    Vector to = k.getEyeLocation().toVector().subtract(eye.toVector());
                    double dist = to.length();
                    if (dist <= 8 && dist > 0.5) {
                        to.multiply(1 / dist);
                        boolean aimed = dir.dot(to) > 0.97;
                        boolean facing = k.getEyeLocation().getDirection().dot(to.clone().multiply(-1)) > 0.6;
                        onFace = aimed && facing && p.hasLineOfSight(k);
                    }
                }
                v.blindAim = onFace ? v.blindAim + DT : 0;
                if (v.blindAim >= 0.6) {
                    v.blindAim = 0;
                    k.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 50, 0, false, false));
                    sound(k.getLocation(), Sound.ENTITY_PLAYER_HURT_ON_FIRE, 1f, 1.6f);
                    notice(p, text("눈부심!", NamedTextColor.GOLD));
                    score(v.id, BOLD, 1500);
                    if (carried != null && k.equals(carrier)) {
                        Survivor freed = survivors.get(carried);
                        Player fp = Bukkit.getPlayer(carried);
                        release();
                        if (freed != null) {
                            freed.state = State.INJURED;
                            if (fp != null) {
                                fp.setWalkSpeed(WALK);
                            }
                            broadcast(text(freed.name + " 님이 손전등 덕분에 풀려났습니다", NamedTextColor.GREEN));
                        }
                    }
                }
            }
        }
        if (v.item == Item.MEDKIT && v.state == State.INJURED && p.isSneaking()
                && p.getVelocity().clone().setY(0).lengthSquared() < 0.002 && v.charges > 0
                && active(holds.get(v.id), now) == null && v.deepWound <= 0) {
            v.charges -= DT;
            v.heal += DT;
            if (v.heal >= s.healSeconds()) {
                v.heal = 0;
                v.state = State.HEALTHY;
                v.mangled = false;
                notice(p, text("구급상자로 치료했습니다", NamedTextColor.GREEN));
            }
        }
        if (v.charges <= 0 && v.item != Item.KEY) {
            notice(p, text(v.item.label + "을(를) 다 썼습니다", NamedTextColor.GRAY));
            v.item = null;
            v.lightOn = false;
            p.getInventory().setItemInOffHand(null);
            return;
        }
        if (now % 10 == 0) {
            p.getInventory().setItemInOffHand(itemStack(v.item, v.charges));
        }
    }

    private void openHatch() {
        hatchOpen = true;
        Models.set(hatchModel, "hatch_open");
        sound(hatchAt, Sound.BLOCK_IRON_TRAPDOOR_OPEN, 2f, 0.5f);
        sound(hatchAt, Sound.ITEM_ELYTRA_FLYING, 1f, 0.5f);
        for (Survivor v : survivors.values()) {
            Player p = Bukkit.getPlayer(v.id);
            if (p != null && v.active()) {
                notice(p, text("해치가 열렸습니다. 바람 소리를 따라가 스페이스로 뛰어드세요", NamedTextColor.GOLD));
            }
        }
        ctx.event("해치 열림");
    }

    /** 살인마가 해치를 닫으면 원작처럼 탈출구에 전기가 들어오고 붕괴가 시작된다. */
    private void closeHatch(Player k) {
        hatchOpen = false;
        hatchClosed = true;
        Models.set(hatchModel, "hatch");
        sound(hatchAt, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 2.5f, 0.5f);
        if (!powered) {
            powered = true;
            for (Spot gate : gates) {
                if (gate.model != null) {
                    gate.model.setGlowColorOverride(Color.fromRGB(255, 200, 60));
                    gate.model.setGlowing(true);
                }
            }
        }
        if (collapseLeft < 0) {
            collapseLeft = s.collapseSeconds();
        }
        broadcast(text("살인마가 해치를 닫았습니다. 탈출구에 전기가 들어옵니다", NamedTextColor.RED));
        ctx.event("해치 닫힘: " + k.getName());
    }

    private void escapeBy(Survivor v, Player p, String how) {
        v.state = State.ESCAPED;
        checks.remove(v.id);
        clearEffects(p);
        p.setGameMode(GameMode.SPECTATOR);
        p.showTitle(Title.title(text("탈출 성공", NamedTextColor.GREEN), text(how, NamedTextColor.GRAY)));
        broadcast(text(v.name + " 님이 " + how + "로 탈출했습니다", NamedTextColor.GREEN));
        ctx.event("탈출: " + v.name + " (" + how + ")");
        score(v.id, SURV, 5000);
        if (hatchOpen && "해치".equals(how)) {
            hatchOpen = false;
            hatchClosed = true;
            Models.set(hatchModel, "hatch");
        }
    }

    // ------------------------------------------------------------------ 생존자 봇 (혼자 살인마 연습)

    /** 생존자 봇: 보이는 몸(마네킹, 사람 모양). 길은 BotNav(A*)로 찾고, 길을 따라 직접 옮긴다. */
    static final class SBot {
        org.bukkit.entity.Mannequin body;
        List<Location> path = new ArrayList<>();
        int pathAt;
        int nextPlan;
        int lastThreat = -1000;
        int repairGen = -1;
        int nextCheck;
        int nextWiggle;
        int hasteUntil;
        int nextSwing;
        int steps;
        boolean lastTeleport;
        /** 남을 구출하는 진행(초), 치료받는 동안 멈춰 있는 틱. */
        double rescueWork;
        int holdStillUntil;
        String lastPoint = "";
    }

    private static final double BOT_CRAWL = 0.05;

    private org.bukkit.entity.LivingEntity bodyOf(Survivor v) {
        if (v == null) {
            return null;
        }
        if (v.bot != null) {
            return v.bot.body != null && v.bot.body.isValid() ? v.bot.body : null;
        }
        return Bukkit.getPlayer(v.id);
    }

    private void spawnSurvivorBot(Survivor v, Location at) {
        SBot b = v.bot;
        for (int cx = -1; cx <= Rustyard.W / 16; cx++) {
            for (int cz = -1; cz <= Rustyard.D / 16; cz++) {
                world.addPluginChunkTicket(cx, cz, ctx.plugin());
            }
        }
        Location spawn = at.clone().add(ThreadLocalRandom.current().nextDouble(-1, 1), 0, ThreadLocalRandom.current().nextDouble(-1, 1));
        b.body = ctx.track(world.spawn(spawn, org.bukkit.entity.Mannequin.class, m -> {
            m.customName(text(v.name, NamedTextColor.WHITE));
            m.setCustomNameVisible(false);
            m.setInvulnerable(true);
            m.setGravity(false);
            m.setCollidable(false);
            m.setPersistent(false);
        }));
        b.nextPlan = now() + ThreadLocalRandom.current().nextInt(10, 40);
        b.nextCheck = now() + ThreadLocalRandom.current().nextInt(80, 160);
    }

    private void removeBotBody(Survivor v) {
        if (v.bot == null) {
            return;
        }
        if (v.bot.body != null && v.bot.body.isValid()) {
            v.bot.body.remove();
        }
        removeLegs(v);
    }

    private int botsRepairing(int gen) {
        int n = 0;
        for (Survivor v : survivors.values()) {
            if (v.bot != null && v.bot.repairGen == gen && chaseable(v)) {
                n++;
            }
        }
        return n;
    }

    private void tickSurvivorBot(Survivor v, int now) {
        SBot b = v.bot;
        if (b.body == null || !b.body.isValid()) {
            return;
        }
        Location at = b.body.getLocation();
        Player k = killerPlayer();
        // 살인마가 가깝거나 보이면 위협
        if (k != null && k.getWorld().equals(world) && chaseable(v)) {
            double d = k.getLocation().distance(at);
            if (d < 7 || (d < 20 && now % 5 == 0 && b.body.hasLineOfSight(k))) {
                b.lastThreat = now;
            }
        }
        boolean threatened = now - b.lastThreat < 80;
        if ((v.state == State.INJURED || v.state == State.DYING) && now >= v.nextGroan) {
            v.nextGroan = now + ThreadLocalRandom.current().nextInt(50, 100);
            world.playSound(at, Sound.ENTITY_PLAYER_HURT, SoundCategory.PLAYERS, 0.45f,
                    (float) ThreadLocalRandom.current().nextDouble(0.55, 0.7));
        }
        switch (v.state) {
            case HEALTHY, INJURED -> {
                if (v.state == State.INJURED && now % 6 == 0) {
                    world.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.8, 0), 2, 0.15, 0.2, 0.15, 0,
                            Material.REDSTONE_BLOCK.createBlockData());
                }
                double speed = RUN * (now < b.hasteUntil || now < v.protectedUntil ? 1.5 : 1.0);
                botHelped(v, now);
                if (now < b.holdStillUntil && !threatened) {
                    return;
                }
                if (threatened && k != null) {
                    b.repairGen = -1;
                    b.rescueWork = 0;
                    botPallet(v, k);
                    if (now >= b.nextPlan || b.pathAt >= b.path.size()) {
                        planFlee(b, k.getLocation());
                        b.nextPlan = now + 20;
                    }
                    stepBot(b, speed);
                    return;
                }
                if (botEscape(v, now, speed) || botRescue(v, now, speed) || botHeal(v, now, speed)
                        || botTotem(v, now, speed)) {
                    b.repairGen = -1;
                    return;
                }
                Spot g = b.repairGen >= 0 ? gens.get(b.repairGen) : null;
                if (g != null && (g.done || now < g.blockedUntil)) {
                    b.repairGen = -1;
                    g = null;
                }
                if (g != null) {
                    // 수리 중: 발전기를 보고 손을 놀린다, 가끔 스킬 체크
                    face(b.body, g.center());
                    if (now >= b.nextSwing) {
                        b.body.swingMainHand();
                        b.nextSwing = now + ThreadLocalRandom.current().nextInt(8, 16);
                    }
                    if (now >= b.nextCheck) {
                        b.nextCheck = now + ThreadLocalRandom.current().nextInt(70, 150);
                        double roll = ThreadLocalRandom.current().nextDouble();
                        if (roll < 0.1) {
                            add(g, null, -s.repairSeconds() * 0.10);
                            custom(g.center(), "skill.fail", SoundCategory.BLOCKS, 2f, 1f);
                            world.spawnParticle(Particle.LARGE_SMOKE, g.center().add(0, 0.8, 0), 12, 0.3, 0.3, 0.3, 0.02);
                            if (k != null) {
                                alerts.add(new Mark(g.center(), now + 60, Color.YELLOW));
                            }
                            ctx.event("스킬 체크 실패: " + v.name);
                        } else if (roll < 0.25) {
                            add(g, null, s.repairSeconds() * 0.01);
                        }
                    }
                    return;
                }
                // 고칠 발전기를 찾아 간다
                int best = -1;
                double bestScore = Double.MAX_VALUE;
                for (int i = 0; i < gens.size(); i++) {
                    Spot o = gens.get(i);
                    if (o.done || now < o.blockedUntil) {
                        continue;
                    }
                    double score = o.center().distanceSquared(at) + botsRepairing(i) * 400;
                    if (score < bestScore) {
                        bestScore = score;
                        best = i;
                    }
                }
                if (best < 0) {
                    return;
                }
                Spot target = gens.get(best);
                if (flat(at, target.target()) <= 1.3 * 1.3 && Math.abs(at.getY() - target.center().getY()) < 1.6) {
                    b.repairGen = best;
                    b.path.clear();
                    return;
                }
                if (now >= b.nextPlan || b.pathAt >= b.path.size()) {
                    planTo(b, target.target());
                    b.nextPlan = now + 40;
                }
                stepBot(b, speed);
            }
            case DYING -> {
                b.repairGen = -1;
                if (botHelped(v, now)) {
                    return;
                }
                v.bleedLeft -= DT;
                if (v.bleedLeft <= 0) {
                    die(v, "출혈");
                    return;
                }
                if (k != null && k.getLocation().distanceSquared(at) < 30 * 30) {
                    if (now >= b.nextPlan || b.pathAt >= b.path.size()) {
                        planFlee(b, k.getLocation());
                        b.nextPlan = now + 40;
                    }
                    stepBot(b, BOT_CRAWL);
                }
            }
            case CARRIED -> {
                if (now >= b.nextWiggle) {
                    b.nextWiggle = now + ThreadLocalRandom.current().nextInt(5, 10);
                    wiggle(v, null);
                }
            }
            case HOOKED -> {
                Location spot = hookSpot(v.hook);
                if (v.sacrificeAt > 0) {
                    tickSacrifice(v, b.body, spot, now - v.sacrificeAt);
                    return;
                }
                if (at.distanceSquared(spot) > 0.01) {
                    b.body.teleport(spot);
                }
                List<Player> savers = holders("player:" + v.id, v.id);
                if (!savers.isEmpty()) {
                    v.rescue += DT;
                    if (v.rescue >= s.rescueSeconds()) {
                        Player saver = savers.get(0);
                        unhookBot(v, saver.getName(), saver.getUniqueId());
                    }
                    return;
                }
                v.rescue = 0;
                if (v.hookStage >= 2) {
                    animateLegs(v, spot, now);
                    // 버티기 스킬 체크: 가끔 놓친다
                    if (now >= v.lastStruggle) {
                        v.lastStruggle = now + ThreadLocalRandom.current().nextInt(60, 100);
                        if (ThreadLocalRandom.current().nextDouble() < 0.08 && v.struggleFails < 3) {
                            v.struggleFails++;
                            v.stageLeft -= 20;
                            sound(spot, Sound.ENTITY_PLAYER_HURT, 1f, 0.7f);
                        }
                    }
                }
                v.stageLeft -= DT;
                if (v.stageLeft <= 0) {
                    if (v.hookStage == 1) {
                        enterStruggle(v, null);
                    } else {
                        v.hookStage = 3;
                        sacrifice(v, b.body);
                    }
                }
            }
            default -> {
            }
        }
    }

    private static void face(org.bukkit.entity.Entity e, Location target) {
        Location at = e.getLocation();
        double dx = target.getX() - at.getX();
        double dz = target.getZ() - at.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        if (Math.abs(wrap(yaw - at.getYaw())) > 3) {
            e.setRotation(yaw, 0);
        }
    }

    /** goal 까지의 길을 구한다 (도달 못 하면 가장 가까운 곳까지). */
    private boolean planTo(SBot b, Location goal) {
        List<Location> path = BotNav.find(world, b.body.getLocation(), goal, 5000);
        if (path.isEmpty()) {
            return false;
        }
        b.path = path;
        b.pathAt = 0;
        return true;
    }

    /** 살인마 반대쪽으로 10~15칸 떨어진, 갈 수 있는 곳을 몇 군데 시험해 가장 먼 곳으로. */
    private void planFlee(SBot b, Location from) {
        Location at = b.body.getLocation();
        Vector away = at.toVector().subtract(from.toVector()).setY(0);
        double base = away.lengthSquared() < 1e-4 ? ThreadLocalRandom.current().nextDouble(Math.PI * 2)
                : Math.atan2(away.getZ(), away.getX());
        List<Location> bestPath = null;
        double bestScore = -1;
        for (int i = 0; i < 4; i++) {
            double angle = base + ThreadLocalRandom.current().nextDouble(-1.1, 1.1);
            double dist = ThreadLocalRandom.current().nextDouble(10, 15);
            Location goal = at.clone().add(Math.cos(angle) * dist, 0, Math.sin(angle) * dist);
            if (!planTo(b, goal)) {
                continue;
            }
            Location end = b.path.get(b.path.size() - 1);
            double score = end.distanceSquared(from);
            if (score > bestScore) {
                bestScore = score;
                bestPath = b.path;
            }
        }
        if (bestPath != null) {
            b.path = bestPath;
            b.pathAt = 0;
        }
    }

    /** 길을 따라 speed 만큼 (틱당 칸) 몸을 옮긴다. */
    private void stepBot(SBot b, double speed) {
        Location at = b.body.getLocation();
        while (b.pathAt < b.path.size()) {
            Location point = b.path.get(b.pathAt);
            double tx = point.getBlockX() + 0.5;
            double tz = point.getBlockZ() + 0.5;
            double ty = point.getBlockY();
            double dx = tx - at.getX();
            double dz = tz - at.getZ();
            double dy = ty - at.getY();
            double flat = Math.hypot(dx, dz);
            if (flat < 0.15) {
                b.pathAt++;
                continue;
            }
            double move = Math.min(speed, flat);
            Location next = at.clone().add(dx / flat * move, dy * Math.min(1, move / flat), dz / flat * move);
            next.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
            next.setPitch(0);
            b.lastTeleport = b.body.teleport(next);
            b.steps++;
            b.lastPoint = point.getBlockX() + "," + point.getBlockY() + "," + point.getBlockZ() + " pathAt=" + b.pathAt;
            return;
        }
    }

    /** 살인마에게 맞은 봇. saw 면 바로 쓰러진다. */
    private void struckBot(Survivor v, boolean saw) {
        SBot b = v.bot;
        int now = now();
        Location at = b.body.getLocation();
        sound(at, Sound.ENTITY_PLAYER_HURT, 1.5f, 0.8f);
        world.spawnParticle(Particle.DUST, at.clone().add(0, 1, 0), 30, 0.3, 0.4, 0.3, 0,
                new Particle.DustOptions(Color.fromRGB(150, 0, 0), 1.5f));
        b.repairGen = -1;
        b.lastThreat = now;
        if (killerHas(Perk.SLOPPY_BUTCHER)) {
            v.mangled = true;
        }
        if (!saw && v.state == State.HEALTHY && !exposed(v, now)) {
            v.state = State.INJURED;
            v.heal = 0;
            b.hasteUntil = now + 40;
            b.nextPlan = now;
            ctx.event("공격: " + v.name + " 부상");
            return;
        }
        v.state = State.DYING;
        v.heal = 0;
        b.path.clear();
        b.body.setPose(Pose.SWIMMING, true);
        broadcast(text(v.name + " 님이 쓰러졌습니다", NamedTextColor.RED));
        ctx.event("공격: " + v.name + " 빈사");
    }

    /** 살인마가 우클릭으로 겨눈 쓰러진 봇. */
    private Survivor aimedDyingBot(Player k) {
        Location eye = k.getEyeLocation();
        Survivor best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (Survivor v : survivors.values()) {
            if (v.bot == null || v.state != State.DYING || v.bot.body == null || !v.bot.body.isValid()) {
                continue;
            }
            double score = aim(eye, v.bot.body.getLocation().add(0, 0.3, 0), 2.8);
            if (score > bestScore) {
                bestScore = score;
                best = v;
            }
        }
        return best;
    }

    private void carryBot(Player k, Survivor v) {
        v.state = State.CARRIED;
        v.wiggles = 0;
        v.wiggleTime = 0;
        carried = v.id;
        carrier = k;
        k.setWalkSpeed(WALK);
        v.bot.path.clear();
        v.bot.nextWiggle = now() + 40;
        v.bot.body.setPose(Pose.SWIMMING, true);
        sound(v.bot.body.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 0.6f);
        ctx.event("업기: " + v.name);
    }

    private void hookBot(int index, Survivor v) {
        release();
        v.hookStage++;
        v.state = State.HOOKED;
        hookCount++;
        v.hook = index;
        v.rescue = 0;
        v.selfTries = 0;
        v.stageLeft = s.hookPhase();
        Location spot = hookSpot(index);
        v.bot.body.setPose(Pose.STANDING, false);
        v.bot.body.teleport(spot);
        Location shoulder = spot.clone().add(0, 1.4, 0);
        sound(shoulder, Sound.ITEM_TRIDENT_HIT, 1.5f, 0.6f);
        sound(shoulder, Sound.ENTITY_PLAYER_HURT, 1.5f, 0.7f);
        world.spawnParticle(Particle.DUST, shoulder, 30, 0.2, 0.2, 0.2, 0,
                new Particle.DustOptions(Color.fromRGB(140, 0, 0), 1.4f));
        ctx.event("갈고리: " + v.name + " " + v.hookStage + "번째");
        score(killer, SAC, 500);
        if (killerHas(Perk.POP)) {
            popUntil = now() + 20 * 45;
        }
        if (v.hookStage > 2) {
            broadcast(text(v.name + " 님이 세 번째로 걸렸습니다", NamedTextColor.DARK_RED));
            sacrifice(v, v.bot.body);
            return;
        }
        if (v.hookStage == 2) {
            enterStruggle(v, null);
        }
        broadcast(text(v.name + " 님이 갈고리에 걸렸습니다 (" + v.hookStage + "단계)", NamedTextColor.RED));
    }


    // ---------------- 생존자 봇: 구출, 치료, 토템, 판자, 탈출

    /** 목표 근처(near 칸)까지 걸어간다. 도착하면 true. */
    private boolean botGo(SBot b, Location target, double near, double speed, int now) {
        Location at = b.body.getLocation();
        if (flat(at, target) <= near * near && Math.abs(at.getY() - target.getY()) < 2.2) {
            b.path.clear();
            face(b.body, target);
            return true;
        }
        if (now >= b.nextPlan || b.pathAt >= b.path.size()) {
            planTo(b, target);
            b.nextPlan = now + 30;
        }
        stepBot(b, speed);
        return false;
    }

    private boolean killerNear(Location at, double range) {
        Player k = killerPlayer();
        return k != null && k.getWorld().equals(at.getWorld()) && k.getLocation().distanceSquared(at) < range * range;
    }

    /** 사람이 봇을 치료하는 중이면 봇은 멈춰 있고 치료가 쌓인다. */
    private boolean botHelped(Survivor v, int now) {
        List<Player> healers = holders("player:" + v.id, v.id);
        if (healers.isEmpty() || !(v.state == State.INJURED || v.state == State.DYING)) {
            return false;
        }
        v.bot.holdStillUntil = now + 6;
        v.heal += rate(healers.size()) * DT;
        healers.forEach(h -> score(h.getUniqueId(), ALT, 1000 * DT / s.healSeconds()));
        if (v.heal >= s.healSeconds()) {
            healOneState(v);
        }
        return true;
    }

    /** 한 단계 치료 (쓰러짐 → 부상, 부상 → 건강). 사람과 봇 모두. */
    private void healOneState(Survivor v) {
        v.heal = 0;
        Player p = Bukkit.getPlayer(v.id);
        if (v.state == State.DYING) {
            v.state = State.INJURED;
            if (p != null) {
                p.setPose(Pose.STANDING, false);
                p.setWalkSpeed(WALK);
            } else if (v.bot != null && v.bot.body != null) {
                v.bot.body.setPose(Pose.STANDING, false);
            }
            broadcast(text(v.name + " 님이 일어났습니다", NamedTextColor.GREEN));
        } else if (v.state == State.INJURED) {
            v.state = State.HEALTHY;
            v.mangled = false;
            if (p != null) {
                notice(p, text("치료 완료", NamedTextColor.GREEN));
            }
        }
    }

    private boolean botEscape(Survivor v, int now, double speed) {
        SBot b = v.bot;
        if (hatchOpen && hatchAt != null) {
            Location h = hatchAt.clone().add(0.5, 0, 0.5);
            if (botGo(b, h, 0.8, speed, now)) {
                escapeBot(v, "해치");
            }
            return true;
        }
        if (!powered) {
            return false;
        }
        Spot open = null;
        for (Spot g : gates) {
            if (g.done) {
                open = g;
            }
        }
        if (open != null) {
            Location exit = open.exit != null ? open.exit : open.center();
            if (botGo(b, exit, Math.max(1.0, s.escapeRadius() - 0.5), speed, now)
                    || escaped(b.body.getLocation(), open, s.escapeRadius() * s.escapeRadius())) {
                escapeBot(v, "탈출구");
            }
            return true;
        }
        Spot best = null;
        for (Spot g : gates) {
            if (best == null || g.center().distanceSquared(b.body.getLocation()) < best.center().distanceSquared(b.body.getLocation())) {
                best = g;
            }
        }
        if (best == null) {
            return false;
        }
        if (botGo(b, best.center(), 1.6, speed, now)) {
            best.progress += DT;
            score(v.id, OBJ, 1250 * DT / s.gateSeconds());
            if (now % 15 == 0) {
                b.body.swingMainHand();
            }
        }
        return true;
    }

    private void escapeBot(Survivor v, String how) {
        v.state = State.ESCAPED;
        removeBotBody(v);
        broadcast(text(v.name + " 님이 " + how + "로 탈출했습니다", NamedTextColor.GREEN));
        ctx.event("탈출: " + v.name + " (" + how + ")");
        score(v.id, SURV, 5000);
        if ("해치".equals(how) && hatchOpen) {
            hatchOpen = false;
            hatchClosed = true;
            Models.set(hatchModel, "hatch");
        }
    }

    private boolean botRescue(Survivor v, int now, double speed) {
        SBot b = v.bot;
        Survivor target = null;
        double best = 60 * 60;
        for (Survivor o : survivors.values()) {
            if (o == v || o.state != State.HOOKED || o.sacrificeAt > 0 || o.hook < 0) {
                continue;
            }
            Location spot = hookSpot(o.hook);
            if (killerNear(spot, 10)) {
                continue;
            }
            double d = spot.distanceSquared(b.body.getLocation());
            if (d < best) {
                best = d;
                target = o;
            }
        }
        if (target == null) {
            b.rescueWork = 0;
            return false;
        }
        Location spot = hookSpot(target.hook);
        if (botGo(b, spot, 1.4, speed, now)) {
            b.rescueWork += DT;
            if (now % 10 == 0) {
                b.body.swingMainHand();
            }
            if (b.rescueWork >= s.rescueSeconds()) {
                b.rescueWork = 0;
                Player tp = Bukkit.getPlayer(target.id);
                if (target.bot != null) {
                    unhookBot(target, v.name, v.id);
                } else if (tp != null) {
                    unhook(target, tp, null);
                    broadcast(text(v.name + " 님이 " + target.name + " 님을 구출했습니다", NamedTextColor.GREEN));
                    score(v.id, ALT, 1500);
                }
            }
        }
        return true;
    }

    private void unhookBot(Survivor v, String by, UUID rescuer) {
        v.state = State.INJURED;
        v.heal = 0;
        v.rescue = 0;
        removeLegs(v);
        Location spot = hookSpot(v.hook);
        v.hook = -1;
        SBot b = v.bot;
        Location ground = spot.clone();
        for (int dy = 0; dy >= -3; dy--) {
            if (BotNav.standable(world, ground.getBlockX(), spot.getBlockY() + dy, ground.getBlockZ())) {
                ground.setY(spot.getBlockY() + dy);
                break;
            }
        }
        b.body.teleport(ground);
        b.body.setPose(Pose.STANDING, false);
        b.path.clear();
        v.protectedUntil = now() + UNHOOK_PROTECTION;
        b.hasteUntil = now() + 40;
        sound(ground, Sound.ENTITY_PLAYER_HURT, 1f, 1.1f);
        broadcast(text(by + " 님이 " + v.name + " 님을 구출했습니다", NamedTextColor.GREEN));
        ctx.event("구출: " + v.name);
        score(rescuer, ALT, 1500);
    }

    private boolean botHeal(Survivor v, int now, double speed) {
        SBot b = v.bot;
        if (v.state != State.HEALTHY) {
            return false;
        }
        Survivor target = null;
        double best = 24 * 24;
        for (Survivor o : survivors.values()) {
            org.bukkit.entity.LivingEntity ob = bodyOf(o);
            if (o == v || ob == null || !(o.state == State.DYING || o.state == State.INJURED) || o.locker >= 0) {
                continue;
            }
            if (killerNear(ob.getLocation(), 12)) {
                continue;
            }
            double d = ob.getLocation().distanceSquared(b.body.getLocation());
            if (d < best) {
                best = d;
                target = o;
            }
        }
        if (target == null) {
            return false;
        }
        org.bukkit.entity.LivingEntity tb = bodyOf(target);
        if (botGo(b, tb.getLocation(), 1.3, speed, now)) {
            if (target.bot != null) {
                target.bot.holdStillUntil = now + 6;
            }
            target.heal += rate(1) * DT;
            score(v.id, ALT, 1000 * DT / s.healSeconds());
            if (now % 12 == 0) {
                b.body.swingMainHand();
            }
            if (target.heal >= s.healSeconds()) {
                healOneState(target);
            }
        }
        return true;
    }

    private boolean botTotem(Survivor v, int now, double speed) {
        SBot b = v.bot;
        Totem target = null;
        double best = Double.MAX_VALUE;
        for (Totem t : totems) {
            if (t.broken) {
                continue;
            }
            double d = t.at.distanceSquared(b.body.getLocation());
            double reach = t.hex ? 40 : 10;
            if (d < reach * reach && d < best) {
                best = d;
                target = t;
            }
        }
        if (target == null) {
            return false;
        }
        Location at = target.at.clone().add(0.5, 0, 0.5);
        if (botGo(b, at, 1.6, speed, now)) {
            target.cleanse += DT;
            if (now % 10 == 0) {
                b.body.swingMainHand();
                sound(target.at, Sound.ENTITY_SKELETON_STEP, 0.7f, 0.6f);
            }
            if (target.cleanse >= CLEANSE_SECONDS) {
                breakTotem(target, v, null);
            }
        }
        return true;
    }

    /** 쫓기다 살인마가 바로 뒤(3.5칸)에 있고 세워진 판자가 옆에 있으면 내린다. */
    private void botPallet(Survivor v, Player k) {
        Location at = v.bot.body.getLocation();
        if (k.getLocation().distanceSquared(at) > 3.5 * 3.5) {
            return;
        }
        for (Pallet pallet : pallets) {
            if (!pallet.down && !pallet.broken && flat(at, pallet.center()) <= 1.8 * 1.8) {
                dropPallet(null, pallet);
                // 판자(보이지 않는 벽) 안에 끼지 않게 살인마 반대쪽으로 밀어 낸다
                double side = Math.signum(at.toVector().subtract(pallet.center().toVector()).dot(pallet.travel()));
                Location out = pallet.center().add(pallet.travel().multiply(side == 0 ? 1 : side * 1.1));
                out.setY(at.getY());
                v.bot.body.teleport(out);
                v.bot.path.clear();
                v.bot.nextPlan = now();
                return;
            }
        }
    }

    /** 진단: 봇 상태 한 줄씩. */
    void logBots() {
        for (Survivor v : survivors.values()) {
            if (v.bot != null) {
                Location at = v.bot.body == null ? null : v.bot.body.getLocation();
                ctx.plugin().getLogger().info("[BD] 봇 테스트 " + v.name + " " + v.state + " 위치=" + (at == null ? "없음"
                        : at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ()) + " 발전기=" + v.bot.repairGen
                        + " 길=" + v.bot.path.size() + " 걸음=" + v.bot.steps + " 순간이동=" + v.bot.lastTeleport
                        + " 다음점=" + v.bot.lastPoint + " valid=" + (v.bot.body != null && v.bot.body.isValid()));
            }
        }
        for (Spot g : gens) {
            ctx.plugin().getLogger().info("[BD] 봇 테스트 발전기 " + Math.round(g.progress * 10) / 10.0);
        }
        ctx.plugin().getLogger().info("[BD] 봇 테스트 소품 토템=" + totems.size() + " 상자=" + chests.size()
                + " 해치=" + (hatchAt == null ? "없음" : hatchAt.getBlockX() + "," + hatchAt.getBlockY() + "," + hatchAt.getBlockZ()));
    }

    // ------------------------------------------------------------------ 이벤트 (BlockDeadGame 이 넘겨준다)

    // ------------------------------------------------------------------ 전기톱 (살인마 능력)

    // 원작 수치 (위키): 시동 2.5초, 시동 중 이동 3.68/4.6 = 80%, 돌진 10.12 m/s = 생존자 달리기(4 m/s)의 2.53배,
    // 처음 1초는 초당 412도, 그 뒤엔 초당 32도 회전, 쿨타임 맞힘 2.7초 / 부딪힘 2.5초 / 빗나감 2.7초, 쿨 중 이동 40%.
    // 과부하: 시동/돌진 중 초당 +1.5 (시동 0.5초 넘어야), 8초 안 쓰면 초당 -1, 20 이 차면 20초 동안
    // 돌진 12 m/s, 시동 5% 빠르게, 쿨타임 10% 짧게.
    private static final int SAW_REV = 50;
    private static final int SAW_MAX = 20 * 15;  // 안전장치: 버튼 판정이 꼬여도 15초면 끝난다
    private static final int SAW_RUN_EVERY = 25; // 돌진 소리(1.4초)를 다시 트는 간격: 앞뒤가 겹쳐 이어진다
    private static final double RUN = 0.28;      // 생존자 달리기 (틱당 칸)
    private static final double SAW_SPEED = RUN * 10.12 / 4.0;
    private static final double SAW_SPEED_OVERDRIVE = RUN * 12.0 / 4.0;
    private static final double SAW_TURN = Math.toRadians(32.0 / 20);
    private static final double SAW_TURN_START = Math.toRadians(412.0 / 20);
    /** 돌진을 시작하고 이 틱(1초) 동안은 빠르게 꺾인다. */
    private static final int SAW_FREE_TURN = 20;
    private static final float SAW_REV_WALK = 0.8f;
    private static final float SAW_COOL_WALK = 0.4f;
    private static final int SAW_COOL_HIT = 54;
    private static final int SAW_COOL_BUMP = 50;
    private static final int SAW_COOL_MISS = 54;
    private static final double OVERDRIVE_FULL = 20;

    /** 과부하 게이지 (0~20), 과부하가 끝나는 틱, 마지막으로 전기톱을 쓴 틱. */
    private double overdrive;
    private int overdriveUntil;
    private int sawLastUse;
    /** 돌진이 끝난 뒤 버튼을 한 번 떼야 다시 시동이 걸린다 (꾹 누르고 있으면 반복되던 문제). */
    private boolean sawNeedRelease;
    /** 시동 게이지 (틱). 원작처럼 버튼을 떼도 바로 0 이 되지 않고 천천히 줄어든다. */
    private double sawCharge;
    /** 돌진 중 최근 몇 틱 동안 실제로 움직인 거리 (부딪힘 판정). */
    private final java.util.ArrayDeque<Double> sawMoves = new java.util.ArrayDeque<>();

    private enum Saw { IDLE, REV, SPRINT, RECOVER, BUMP }

    private Saw saw = Saw.IDLE;
    private int sawTicks;
    private int sawUntil;
    private boolean sawHeld;
    private Vector sawDir;
    private Location sawLast;

    private boolean has(UUID id, Perk perk) {
        return id != null && perks.getOrDefault(id, Set.of()).contains(perk);
    }

    private boolean killerHas(Perk perk) {
        return has(killer, perk);
    }

    // ------------------------------------------------------------------ 오라 (그 사람에게만 보이는 윤곽선)

    private record Aura(ItemDisplay display, org.bukkit.entity.LivingEntity target, int until) {}

    private final Map<String, Aura> auras = new HashMap<>();

    /** viewer 에게만 target 의 윤곽선을 ticks 동안 보여 준다. 몸 안에 숨은 작은 모형의 빛나는 테두리. */
    /** 원작 '큰 소리 알림': 살인마 화면에 노란 기둥 3초 + 소리. */
    private void loudNoise(Location at) {
        Player k = killerPlayer();
        if (k == null) {
            return;
        }
        alerts.add(new Mark(at.clone(), now() + 60, Color.YELLOW));
        k.playSound(at, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, SoundCategory.PLAYERS, 1.2f, 0.6f);
    }

    /** 부서진 갈고리 복구와, 생존자를 든 살인마에게 보이는 갈고리 오라. */
    private void tickHooksExtra(int now) {
        for (Map.Entry<Integer, Integer> e : new ArrayList<>(hookRepairAt.entrySet())) {
            if (now >= e.getValue()) {
                int hook = e.getKey();
                hookRepairAt.remove(hook);
                brokenHooks.remove(hook);
                Models.set(hookModels.get(hook), "hook");
                sound(hooks.get(hook), Sound.BLOCK_CHAIN_PLACE, 1.2f, 0.6f);
                world.spawnParticle(Particle.LARGE_SMOKE, hooks.get(hook).clone().add(0.5, 1.5, 0.5), 15, 0.3, 0.6, 0.3, 0.01);
            }
        }
        Player k = killerPlayer();
        boolean carrying = k != null && carried != null && k.equals(carrier);
        for (int i = 0; i < hooks.size(); i++) {
            Location center = hooks.get(i).clone().add(0.5, 0.5, 0.5);
            boolean want = carrying && !brokenHooks.contains(i) && !hookTaken(i)
                    && center.getWorld().equals(k.getWorld()) && center.distanceSquared(k.getLocation()) <= 56 * 56;
            ItemDisplay d = hookAuras.get(i);
            if (want && (d == null || !d.isValid())) {
                d = Models.spawn(ctx, center, "hook", (float) (hookYaw.get(i) + Math.PI), 2f);
                d.setVisibleByDefault(false);
                d.setGlowing(true);
                d.setGlowColorOverride(Color.WHITE);
                d.setViewRange(4f);
                k.showEntity(ctx.plugin(), d);
                hookAuras.put(i, d);
            } else if (!want && d != null) {
                d.remove();
                hookAuras.remove(i);
            }
        }
    }

    /** 지하실 갈고리: 땅보다 한참 아래. 원작처럼 희생돼도 부서지지 않는다. */
    private boolean basementHook(int hook) {
        return arenaCenter != null && hooks.get(hook).getY() < arenaCenter.getY() - 2.5;
    }

    private boolean hookTaken(int hook) {
        for (Survivor v : survivors.values()) {
            if (v.state == State.HOOKED && v.hook == hook) {
                return true;
            }
        }
        return false;
    }

    private void aura(Player viewer, org.bukkit.entity.LivingEntity target, int ticks, Color color) {
        if (viewer == null || target == null || viewer.equals(target) || !target.getWorld().equals(viewer.getWorld())) {
            return;
        }
        String key = viewer.getUniqueId() + "|" + target.getUniqueId();
        Aura old = auras.get(key);
        int until = now() + ticks;
        if (old != null && old.display().isValid()) {
            auras.put(key, new Aura(old.display(), target, Math.max(until, old.until())));
            return;
        }
        ItemDisplay d = ctx.track(world.spawn(target.getLocation(), ItemDisplay.class, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setItemStack(Models.item("aura"));
            e.setGlowing(true);
            e.setGlowColorOverride(color);
            e.setTeleportDuration(2);
            float scale = (float) (target.getHeight() / 1.8);
            e.setTransformation(new Transformation(new org.joml.Vector3f(0, 0.5f * scale, 0),
                    new org.joml.Quaternionf(), new org.joml.Vector3f(scale), new org.joml.Quaternionf()));
        }));
        viewer.showEntity(ctx.plugin(), d);
        auras.put(key, new Aura(d, target, until));
    }

    private void tickAuras(int now) {
        for (Map.Entry<String, Aura> e : new ArrayList<>(auras.entrySet())) {
            Aura a = e.getValue();
            if (now > a.until() || !a.target().isValid() || !a.display().isValid()) {
                a.display().remove();
                auras.remove(e.getKey());
                continue;
            }
            Location at = a.target().getLocation();
            at.setPitch(0);
            a.display().teleport(at);
        }
    }

    /** 퍼크로 생기는 오라들. 5틱마다. */
    private void tickPerkAuras(int now) {
        if (now % 5 != 0) {
            return;
        }
        Color yellow = Color.fromRGB(255, 210, 60);
        Color red = Color.fromRGB(220, 30, 30);
        org.bukkit.entity.LivingEntity hunter = hunter();
        // 동족 의식: 걸린 사람이 가진 퍼크로 동료끼리, 갈고리 근처 살인마
        for (Survivor hooked : survivors.values()) {
            if (hooked.state != State.HOOKED || !has(hooked.id, Perk.KINDRED)) {
                continue;
            }
            for (Survivor viewer : survivors.values()) {
                Player vp = Bukkit.getPlayer(viewer.id);
                if (vp == null || !viewer.state.alive()) {
                    continue;
                }
                for (Survivor other : survivors.values()) {
                    Player op = Bukkit.getPlayer(other.id);
                    if (op != null && other.state.alive() && !other.id.equals(viewer.id)) {
                        aura(vp, op, 8, yellow);
                    }
                }
                if (hunter != null && hooked.hook >= 0
                        && hunter.getLocation().distanceSquared(hooks.get(hooked.hook)) <= 16 * 16) {
                    aura(vp, hunter, 8, red);
                }
            }
        }
        // 간호사의 부름: 치료하거나 치료받는 생존자
        Player k = killerPlayer();
        if (k != null && killerHas(Perk.NURSES_CALLING)) {
            for (Survivor v : survivors.values()) {
                Player p = Bukkit.getPlayer(v.id);
                if (p == null || !v.state.alive() || p.getLocation().distanceSquared(k.getLocation()) > 28 * 28) {
                    continue;
                }
                String doing = active(holds.get(v.id), now);
                boolean healing = doing != null && doing.startsWith("player:");
                boolean healed = !helpers(v, p).isEmpty();
                if (healing || healed) {
                    aura(k, p, 8, red);
                }
            }
        }
    }

    private boolean sawBusy() {
        return saw != Saw.IDLE;
    }

    /** 이 엔티티에 붙어 따라다니는 리소스팩 소리 (경기 참가자 모두에게). */
    private void customOn(org.bukkit.entity.Entity on, String key, float volume, float pitch) {
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getWorld().equals(on.getWorld())) {
                p.playSound(on, "blockdead:" + key, SoundCategory.HOSTILE, volume, pitch);
            }
        }
    }

    private void stopSawSounds() {
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.stopSound("blockdead:power.saw_rev", SoundCategory.HOSTILE);
                p.stopSound("blockdead:power.saw_run", SoundCategory.HOSTILE);
            }
        }
    }

    private void cancelSaw(Player k) {
        if (saw == Saw.REV || saw == Saw.SPRINT) {
            stopSawSounds();
        }
        saw = Saw.IDLE;
        sawTicks = 0;
        sawCharge = 0;
        if (k != null && !stunned()) {
            k.setWalkSpeed(killerWalk());
        }
    }

    /**
     * 원작 힐빌리처럼: 아무것도 겨누지 않고 우클릭을 누르고 있으면 2초 동안 시동(느려짐),
     * 다 걸리면 앞으로 빠르게 돌진한다. 방향은 조금씩만 꺾인다. 맞히면 한 번에 쓰러뜨리고,
     * 벽이나 내려간 판자에 부딪히면 휘청인다. 손을 떼면 멈추고 잠깐 느려진다.
     */
    private boolean overdriven(int now) {
        return now < overdriveUntil;
    }

    private void tickSaw(int now) {
        Player k = killerPlayer();
        if (k == null) {
            return;
        }
        tickOverdrive(k, now);
        if (!sawHeld) {
            sawNeedRelease = false;
        }
        if (stunned() || carried != null) {
            if (saw == Saw.REV || saw == Saw.SPRINT) {
                cancelSaw(k);
            }
            return;
        }
        switch (saw) {
            case IDLE -> {
                if (sawHeld && !sawNeedRelease && now >= sawUntil && now >= killerReady && !moves.containsKey(killer)) {
                    saw = Saw.REV;
                    sawTicks = 0;
                    k.setWalkSpeed(killerWalk() * SAW_REV_WALK);
                    customOn(k, "power.saw_rev", 2.5f, 1f);
                } else if (sawCharge > 0) {
                    sawCharge = Math.max(0, sawCharge - 1);
                }
            }
            case REV -> {
                if (!sawHeld) {
                    // 떼면 시동이 멈추고 게이지는 천천히 빠진다 (다시 누르면 남은 만큼부터)
                    stopSawSounds();
                    saw = Saw.IDLE;
                    k.setWalkSpeed(killerWalk());
                    sawUntil = now + 4;
                    return;
                }
                sawLastUse = now;
                sawTicks++;
                if (sawTicks >= 10) {
                    gainOverdrive(now);
                }
                if (sawTicks % 3 == 0) {
                    // 시동 중 배기 연기
                    Location hand = k.getLocation().add(k.getLocation().getDirection().setY(0).multiply(0.6)).add(0, 1.1, 0);
                    k.getWorld().spawnParticle(Particle.SMOKE, hand, 2, 0.08, 0.05, 0.08, 0.01);
                }
                sawCharge += overdriven(now) ? 1.05 : 1.0;
                if (sawCharge >= SAW_REV) {
                    saw = Saw.SPRINT;
                    sawTicks = 0;
                    sawCharge = 0;
                    sawMoves.clear();
                    sawDir = k.getLocation().getDirection().setY(0);
                    if (sawDir.lengthSquared() < 1e-4) {
                        sawDir = new Vector(0, 0, 1);
                    }
                    sawDir.normalize();
                    sawLast = k.getLocation();
                    k.setWalkSpeed(0f);
                    customOn(k, "power.saw_run", 2.5f, 1f);
                }
            }
            case SPRINT -> {
                sawLastUse = now;
                gainOverdrive(now);
                tickSprint(k, now);
            }
            case RECOVER, BUMP -> {
                if (now >= sawUntil) {
                    saw = Saw.IDLE;
                    k.setWalkSpeed(killerWalk());
                }
            }
        }
    }

    private void gainOverdrive(int now) {
        if (overdriven(now)) {
            return;
        }
        overdrive += 1.5 / 20;
        if (overdrive >= OVERDRIVE_FULL) {
            overdrive = 0;
            overdriveUntil = now + 20 * 20;
            Player k = killerPlayer();
            if (k != null) {
                sound(k.getLocation(), Sound.ITEM_FIRECHARGE_USE, 1.5f, 0.6f);
                sound(k.getLocation(), Sound.BLOCK_FIRE_AMBIENT, 2f, 0.8f);
                notice(k, text("과부하", NamedTextColor.AQUA));
            }
        }
    }

    /** 과부하 게이지 (화면 오른쪽 아래 막대). 과부하 중에는 남은 시간이 줄어들고 전기톱에서 푸른 불꽃이 난다. */
    private void tickOverdrive(Player k, int now) {
        if (!overdriven(now) && saw != Saw.REV && saw != Saw.SPRINT && now - sawLastUse > 20 * 8) {
            overdrive = Math.max(0, overdrive - 1.0 / 20);
        }
        if (overdriven(now) && now % 3 == 0) {
            Location saw = k.getLocation().add(k.getLocation().getDirection().setY(0).multiply(0.6)).add(0, 1.0, 0);
            k.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, saw, 2, 0.12, 0.08, 0.12, 0.01);
        }
    }

    /** 쿨타임 틱 (과부하 중 10% 짧게). */
    private int sawCool(int ticks) {
        return overdriven(now()) ? (int) Math.round(ticks * 0.9) : ticks;
    }

    private void tickSprint(Player k, int now) {
        sawTicks++;
        if (!sawHeld || sawTicks > SAW_MAX) {
            // 원작처럼 버튼을 떼면 돌진이 끝나고 빗나감 쿨타임
            endSprint(k, now, sawCool(SAW_COOL_MISS));
            return;
        }
        // 바라보는 쪽으로 조금씩만 꺾는다
        Vector look = k.getLocation().getDirection().setY(0);
        if (look.lengthSquared() > 1e-4) {
            look.normalize();
            double current = Math.atan2(sawDir.getZ(), sawDir.getX());
            double wanted = Math.atan2(look.getZ(), look.getX());
            double diff = Math.atan2(Math.sin(wanted - current), Math.cos(wanted - current));
            // 돌진 직후 잠깐은 원하는 쪽으로 확 꺾을 수 있다
            double limit = sawTicks <= SAW_FREE_TURN ? SAW_TURN_START : SAW_TURN;
            double turned = current + Math.max(-limit, Math.min(limit, diff));
            sawDir = new Vector(Math.cos(turned), 0, Math.sin(turned));
        }
        Vector v = sawDir.clone().multiply(overdriven(now) ? SAW_SPEED_OVERDRIVE : SAW_SPEED);
        v.setY(Math.min(0, k.getVelocity().getY()));
        k.setVelocity(v);
        if (sawTicks % SAW_RUN_EVERY == 0) {
            customOn(k, "power.saw_run", 2.5f, 1f);
        }
        Location front = k.getLocation().add(sawDir.clone().multiply(0.8)).add(0, 1, 0);
        k.getWorld().spawnParticle(Particle.SMOKE, front, 2, 0.1, 0.1, 0.1, 0.01);
        // 맞힘: 앞쪽 2칸 안의 생존자
        for (Survivor victim : survivors.values()) {
            org.bukkit.entity.LivingEntity p = bodyOf(victim);
            if (p == null || !chaseable(victim) || !p.getWorld().equals(k.getWorld())) {
                continue;
            }
            Vector to = p.getLocation().toVector().subtract(k.getLocation().toVector());
            double dy = Math.abs(to.getY());
            to.setY(0);
            if (to.lengthSquared() <= 2.0 * 2.0 && dy < 1.5
                    && (to.lengthSquared() < 0.5 || to.clone().normalize().dot(sawDir) > 0.3)) {
                if (p instanceof Player pp) {
                    sawHit(k, pp, victim, now);
                } else {
                    endSprint(k, now, sawCool(SAW_COOL_HIT));
                    killerMotion(k, "saw_hit", sawCool(SAW_COOL_HIT));
                    customOn(p, "power.saw_hit", 2f, 1f);
                    score(k.getUniqueId(), BRUT, 500);
                    struckBot(victim, true);
                }
                return;
            }
        }
        // 부딪힘: 서버가 받는 위치는 틱마다 들쭉날쭉해서 한 틱만 보면 안 부딪혀도 멈춘 걸로 잡힌다.
        // 최근 4틱 동안 거의 못 나갔고, 실제로 앞이 막혀 있을 때만 부딪힌 것으로 본다.
        Location at = k.getLocation();
        sawMoves.addLast(Math.hypot(at.getX() - sawLast.getX(), at.getZ() - sawLast.getZ()));
        while (sawMoves.size() > 4) {
            sawMoves.removeFirst();
        }
        if (sawTicks > 6 && sawMoves.size() == 4) {
            double moved = 0;
            for (double d : sawMoves) {
                moved += d;
            }
            if (moved < SAW_SPEED * 4 * 0.3 && blockedAhead(k)) {
                bump(k, now);
                return;
            }
        }
        sawLast = at;
    }

    /** 돌진 방향 바로 앞(0.6칸)에 발이나 머리 높이로 막는 블록이 있는지. */
    private boolean blockedAhead(Player k) {
        Location base = k.getLocation();
        for (double reach : new double[] {0.45, 0.75}) {
            for (double up : new double[] {0.3, 1.2}) {
                org.bukkit.block.Block b = base.clone().add(sawDir.clone().multiply(reach)).add(0, up, 0).getBlock();
                if (b.isCollidable() || b.getType() == Material.BARRIER) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 1인칭 동작을 쿨타임 동안 보여 준다 (아이템 쿨타임 진행도로 프레임이 넘어간다). */
    private String killerMotion;
    private int killerMotionUntil;

    private void killerMotion(Player k, String motion, int ticks) {
        killerMotion = motion;
        killerMotionUntil = now() + ticks;
        setHand(k, "killer_saw:" + motion);
        k.setCooldown(Models.killerHands(), ticks);
    }

    private void endSprint(Player k, int now, int recover) {
        stopSawSounds();
        k.setVelocity(new Vector(0, Math.min(0, k.getVelocity().getY()), 0));
        saw = Saw.RECOVER;
        sawUntil = now + recover;
        sawNeedRelease = true;
        k.setWalkSpeed(killerWalk() * SAW_COOL_WALK);
        killerMotion(k, "saw_miss", recover);
    }

    private void bump(Player k, int now) {
        stopSawSounds();
        k.setVelocity(sawDir.clone().multiply(-0.25).setY(0.05));
        saw = Saw.BUMP;
        sawUntil = now + sawCool(SAW_COOL_BUMP);
        sawNeedRelease = true;
        k.setWalkSpeed(killerWalk() * SAW_COOL_WALK);
        killerMotion(k, "saw_bump", sawUntil - now);
        customOn(k, "power.saw_bump", 2f, 1f);
        Location look = k.getLocation();
        look.setPitch(Math.max(-50f, look.getPitch() - 20f));
        k.teleport(look);
        notice(k, text("부딪혔습니다", NamedTextColor.GRAY));
        ctx.debug("전기톱 부딪힘");
    }

    private void sawHit(Player k, Player victim, Survivor v, int now) {
        score(k.getUniqueId(), BRUT, 500);
        endSprint(k, now, sawCool(SAW_COOL_HIT));
        killerMotion(k, "saw_hit", sawCool(SAW_COOL_HIT));
        customOn(victim, "power.saw_hit", 2f, 1f);
        Particle.DustOptions blood = new Particle.DustOptions(Color.fromRGB(150, 0, 0), 1.6f);
        victim.getWorld().spawnParticle(Particle.DUST, victim.getLocation().add(0, 1, 0), 40, 0.4, 0.5, 0.4, 0, blood);
        flash(victim);
        checks.remove(v.id);
        if (v.protectedUntil > now()) {
            v.protectedUntil = 0;
            v.state = State.INJURED;
            deepWound(v, victim);
            return;
        }
        down(victim, v);
        ctx.event("전기톱: " + v.name + " 빈사");
    }

    /** 바로 빈사로 (전기톱, 두 번째 공격). */
    private void down(Player victim, Survivor v) {
        v.state = State.DYING;
        v.heal = 0;
        victim.removePotionEffect(PotionEffectType.SPEED);
        victim.setPose(Pose.SWIMMING, true);
        victim.setWalkSpeed(0.03f);
        broadcast(text(v.name + " 님이 쓰러졌습니다", NamedTextColor.RED));
    }

    // ------------------------------------------------------------------ 연습용 살인마 봇

    private org.bukkit.entity.Husk bot;
    private Difficulty difficultyBefore;
    private int botStunUntil;
    private int botHitReady;
    private int botWanderAt;
    private final Map<UUID, Integer> botIgnore = new HashMap<>();
    private final Map<UUID, Integer> botDowned = new HashMap<>();

    /** 혼자 시험할 때 쫓아오는 살인마. 원작 규칙대로 때리고, 판자에 기절하고, 공포 반경과 추격 음악도 난다. */
    void enableBot() {
        Location at = arena.location(Arena.Kind.KILLER);
        if (at == null) {
            return;
        }
        // 봇이 있는 곳이 멈춰 있지 않게 경기 동안 맵 청크를 살려 둔다
        for (int cx = -1; cx <= Rustyard.W / 16; cx++) {
            for (int cz = -1; cz <= Rustyard.D / 16; cz++) {
                world.addPluginChunkTicket(cx, cz, ctx.plugin());
            }
        }
        // 평화로움에서는 몹이 사라지고 사람을 적으로 보지도 않는다. 경기 동안만 쉬움으로.
        if (world.getDifficulty() == Difficulty.PEACEFUL) {
            difficultyBefore = Difficulty.PEACEFUL;
            world.setDifficulty(Difficulty.EASY);
        }
        bot = ctx.track(spawnBot(world, at, s.killerScale()));
        org.bukkit.entity.Husk spawned = bot;
        ctx.runLater(() -> {
            if (!ended && (spawned == null || !spawned.isValid())) {
                broadcast(text("연습 살인마를 만들지 못했습니다 (월드 난이도: " + world.getDifficulty() + "). /bd errors 를 확인해 주세요.",
                        NamedTextColor.RED));
                ctx.event("봇 사라짐: 난이도 " + world.getDifficulty());
            }
        }, 40);
        broadcast(text("연습 살인마가 나타났습니다. 판자로 기절시키고, 쓰러지면 4초 뒤 다시 일어납니다.",
                NamedTextColor.GRAY));
    }

    /** Paper 의 '평화로움에서도 사라지지 않기'를 켠다. 성공하면 true. */
    static boolean keepInPeaceful(org.bukkit.entity.Entity e) {
        try {
            Class<?> tri = Class.forName("net.kyori.adventure.util.TriState");
            Object no = tri.getField("FALSE").get(null);
            e.getClass().getMethod("setDespawnInPeacefulOverride", tri).invoke(e, no);
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            return false;
        }
    }

    /** 연습 살인마 몸. 가면과 작업복, 전기톱. */
    static org.bukkit.entity.Husk spawnBot(World world, Location at, double scale) {
        return world.spawn(at, org.bukkit.entity.Husk.class, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM, h -> {
            keepInPeaceful(h);
            h.setCollidable(false); // 사람을 밀지 않는다 (갈고리에 걸린 사람이 밀려 시야가 가리던 문제)
            h.setAdult();
            h.setSilent(true);
            h.setPersistent(false);
            h.setRemoveWhenFarAway(false);
            h.setCanPickupItems(false);
            h.customName(text("연습 살인마", NamedTextColor.RED));
            h.setCustomNameVisible(false);
            org.bukkit.inventory.EntityEquipment eq = h.getEquipment();
            eq.setHelmet(Models.outfit(EquipmentSlot.HEAD));
            eq.setChestplate(Models.outfit(EquipmentSlot.CHEST));
            eq.setLeggings(Models.outfit(EquipmentSlot.LEGS));
            eq.setBoots(Models.outfit(EquipmentSlot.FEET));
            eq.setItemInMainHand(Models.tool("killer_saw", "전기톱", false));
            eq.setItemInOffHand(Models.tool("killer_saw_off", "전기톱", false));
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                try {
                    eq.setDropChance(slot, 0f);
                } catch (IllegalArgumentException ignored) {
                    // 몸통 슬롯 등은 건너뛴다
                }
            }
            setBase(h, org.bukkit.attribute.Attribute.SCALE, scale);
            setBase(h, org.bukkit.attribute.Attribute.MOVEMENT_SPEED, 0.29);
            setBase(h, org.bukkit.attribute.Attribute.FOLLOW_RANGE, 26);
            setBase(h, org.bukkit.attribute.Attribute.ATTACK_DAMAGE, 0.5);
        });
    }

    private static void setBase(org.bukkit.entity.LivingEntity e, org.bukkit.attribute.Attribute attribute, double value) {
        org.bukkit.attribute.AttributeInstance a = e.getAttribute(attribute);
        if (a != null) {
            a.setBaseValue(value);
        }
    }

    /** 공포 반경과 추격의 기준이 되는 살인마: 사람 살인마, 없으면 봇. */
    private org.bukkit.entity.LivingEntity hunter() {
        Player k = killerPlayer();
        if (k != null) {
            return k;
        }
        return bot != null && bot.isValid() ? bot : null;
    }

    private void tickBot(int now) {
        if (bot == null || !bot.isValid()) {
            return;
        }
        if (botStunUntil > 0) {
            if (now < botStunUntil) {
                if (now % 4 == 0) {
                    world.spawnParticle(Particle.CRIT, bot.getEyeLocation().add(0, 0.5, 0), 4, 0.3, 0.1, 0.3, 0.05);
                }
                return;
            }
            botStunUntil = 0;
            bot.setAI(true);
        }
        // 쓰러뜨린 생존자는 2초 뒤 업어서 가장 가까운 갈고리로 간다
        if (carried == null) {
            for (Map.Entry<UUID, Integer> e : new ArrayList<>(botDowned.entrySet())) {
                Survivor v = survivors.get(e.getKey());
                Player p = Bukkit.getPlayer(e.getKey());
                if (v == null || p == null || v.state != State.DYING) {
                    botDowned.remove(e.getKey());
                    continue;
                }
                if (now - e.getValue() >= 40) {
                    botDowned.remove(e.getKey());
                    bot.getPathfinder().moveTo(p.getLocation(), 1.0);
                    if (bot.getLocation().distanceSquared(p.getLocation()) <= 2.5 * 2.5) {
                        carry(bot, p, v);
                    } else {
                        botDowned.put(e.getKey(), now - 30); // 아직 멀면 조금 뒤 다시
                    }
                }
            }
        }
        if (carried != null && bot.equals(carrier)) {
            bot.setTarget(null);
            int hook = nearestHook(bot, 200);
            if (hook >= 0) {
                Location spot = hookSpot(hook);
                if (bot.getLocation().distanceSquared(spot) <= 2.2 * 2.2) {
                    hookCarried(hook);
                    botIgnore.put(v(hook), now + 200);
                    // 걸고 나면 원작 살인마처럼 자리를 뜬다 (걸린 사람 앞을 막거나 밀지 않게)
                    if (!gens.isEmpty()) {
                        Spot g = gens.get(ThreadLocalRandom.current().nextInt(gens.size()));
                        bot.getPathfinder().moveTo(g.center(), 1.0);
                        botWanderAt = now + 200;
                    }
                } else if (now % 10 == 0) {
                    bot.getPathfinder().moveTo(spot, 1.0);
                }
            }
            return;
        }
        org.bukkit.entity.LivingEntity target = bot.getTarget();
        if (target instanceof Player tp) {
            Survivor v = survivors.get(tp.getUniqueId());
            if (v == null || !chaseable(v) || botIgnore.getOrDefault(v.id, 0) > now) {
                bot.setTarget(null);
                target = null;
            }
        } else if (target != null) {
            bot.setTarget(null);
            target = null;
        }
        // 공격은 플러그인이 직접: 가까이서 보이면 휘두른다
        if (target instanceof Player tp && now >= botHitReady
                && tp.getLocation().distanceSquared(bot.getLocation()) <= 2.2 * 2.2 && bot.hasLineOfSight(tp)) {
            Survivor v = survivors.get(tp.getUniqueId());
            bot.swingMainHand();
            sound(bot.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
            if (v != null) {
                botHit(tp, v);
            }
        }
        if (target == null && now % 10 == 0) {
            Player best = null;
            double bestDistance = 24 * 24;
            for (Survivor v : survivors.values()) {
                Player p = Bukkit.getPlayer(v.id);
                if (p == null || !chaseable(v) || botIgnore.getOrDefault(v.id, 0) > now || !p.getWorld().equals(world)) {
                    continue;
                }
                double d = p.getLocation().distanceSquared(bot.getLocation());
                if (d < bestDistance && bot.hasLineOfSight(p)) {
                    bestDistance = d;
                    best = p;
                }
            }
            if (best != null) {
                bot.setTarget(best);
            } else if (now >= botWanderAt && !gens.isEmpty()) {
                // 아무도 안 보이면 발전기를 돌아다닌다
                Spot g = gens.get(ThreadLocalRandom.current().nextInt(gens.size()));
                bot.getPathfinder().moveTo(g.center(), 1.0);
                botWanderAt = now + 200;
            }
        }
    }

    private void botHit(Player victim, Survivor v) {
        int now = now();
        if (now < botHitReady || now < botStunUntil || !chaseable(v) || botIgnore.getOrDefault(v.id, 0) > now) {
            return;
        }
        int cooldown = (int) Math.round(s.hitCooldown() * 20);
        botHitReady = now + cooldown;
        checks.remove(v.id);
        bot.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, cooldown, 2, false, false));
        victim.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 1, false, false));
        sound(victim.getLocation(), Sound.ENTITY_PLAYER_HURT, 1.5f, 0.8f);
        flash(victim);
        if (v.state == State.HEALTHY) {
            v.state = State.INJURED;
            v.heal = 0;
        } else if (v.protectedUntil > now) {
            v.protectedUntil = 0;
            notice(victim, text("구출 보호로 버텼습니다", NamedTextColor.GOLD));
        } else {
            down(victim, v);
            botDowned.put(v.id, now);
            bot.setTarget(null);
        }
    }

    /** 그 갈고리에 걸린 생존자 (없으면 아무 id). */
    private UUID v(int hook) {
        for (Survivor x : survivors.values()) {
            if (x.hook == hook) {
                return x.id;
            }
        }
        return new UUID(0, 0);
    }

    private void stunBot(Location pallet) {
        if (bot == null || !bot.isValid() || flat(bot.getLocation(), pallet) > 1.7 * 1.7) {
            return;
        }
        if (carried != null && bot.equals(carrier)) {
            Survivor freed = survivors.get(carried);
            Player c = Bukkit.getPlayer(carried);
            release();
            if (freed != null && c != null) {
                freed.state = State.INJURED;
                c.setWalkSpeed(WALK);
                broadcast(text(freed.name + " 님이 판자 덕분에 풀려났습니다", NamedTextColor.GREEN));
            }
        }
        botStunUntil = now() + (int) Math.round(s.palletStunSeconds() * 20);
        bot.setAI(false);
        bot.setTarget(null);
        sound(bot.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.6f, 0.6f);
        world.spawnParticle(Particle.CRIT, bot.getEyeLocation(), 25, 0.4, 0.3, 0.4, 0.2);
    }

    void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !involves(victim.getUniqueId())) {
            return;
        }
        event.setCancelled(true);
        if (event instanceof EntityDamageByEntityEvent fromBot && bot != null && fromBot.getDamager().equals(bot)) {
            Survivor v = survivors.get(victim.getUniqueId());
            if (v != null) {
                botHit(victim, v);
            }
            return;
        }
        if (event instanceof EntityDamageByEntityEvent byEntity
                && byEntity.getDamager() instanceof Player attacker
                && attacker.getUniqueId().equals(killer) && !stunned() && !sawBusy()) {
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
        UUID id = p.getUniqueId();
        if (block == null || !involves(id) || moves.containsKey(id)) {
            return;
        }
        boolean isKiller = id.equals(killer);
        if (isKiller && stunned()) {
            event.setCancelled(true);
            return;
        }
        if (isKiller && carried != null) {
            event.setCancelled(true);
            tryHook(p);
            return;
        }
        if (!isKiller) {
            giveHands(p);
        }
        int locker = lockerAt(block);
        if (locker >= 0) {
            event.setCancelled(true);
            Survivor v = survivors.get(id);
            if (isKiller) {
                searchLocker(p, locker);
            } else if (v != null && v.active()) {
                enterLocker(p, v, locker);
            }
            return;
        }
        String key = spotKey(block);
        if (key == null && isKiller) {
            key = palletKey(block);
        }
        if (key != null) {
            // 블록 자체의 동작(화로 열기 등)만 막고, 손 아이템 사용(누르고 있기)은 그대로 둔다.
            event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
            holds.put(id, new Hold(key, now()));
        }
    }

    private void searchLocker(Player k, int index) {
        Locker locker = lockers.get(index);
        if (locker.hidden == null) {
            sound(locker.block, Sound.BLOCK_IRON_DOOR_OPEN, 0.8f, 0.8f);
            notice(k, text("비어 있습니다", NamedTextColor.GRAY));
            return;
        }
        Survivor v = survivors.get(locker.hidden);
        Player p = Bukkit.getPlayer(locker.hidden);
        leaveLocker(v, p);
        if (p != null) {
            v.state = State.DYING;
            pickUp(k, p, v);
            broadcast(text(v.name + " 님이 로커에서 붙잡혔습니다", NamedTextColor.RED));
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
        if (p.getUniqueId().equals(killer) && stunned()) {
            return;
        }
        if (p.getUniqueId().equals(killer)) {
            pickUp(p, target, v);
        } else {
            holds.put(p.getUniqueId(), new Hold("player:" + v.id, now()));
            giveHands(p);
        }
        // 손 아이템 사용이 이어지도록 상호작용만 막지 않고 둔다.
        event.setCancelled(false);
    }

    void onSneak(Player p) {
        Survivor v = survivors.get(p.getUniqueId());
        if (v == null || v.state != State.CARRIED) {
            return;
        }
        wiggle(v, p);
    }

    /** 업힌 사람의 몸부림 한 번 (사람은 웅크리기, 봇은 저절로). p 는 봇이면 null. */
    private void wiggle(Survivor v, Player p) {
        v.wiggles++;
        // 원작처럼 몸부림은 누적 시간: 한 번 누를 때마다 0.5초 동안 몸부림친 것으로 친다
        v.wiggleUntil = now() + 10;
        // 원작처럼 몸부림치면 업은 쪽이 좌우로 휘청인다
        if (carrier != null && carrier.isValid()) {
            double yaw = Math.toRadians(carrier.getLocation().getYaw());
            double side = (v.wiggles % 2 == 0 ? 1 : -1) * 0.18;
            carrier.setVelocity(carrier.getVelocity().add(new Vector(-Math.cos(yaw) * side, 0, -Math.sin(yaw) * side)));
        }
    }

    /** 업힌 사람의 몸부림 시간을 쌓고, 16초가 되면 빠져나온다. */
    private void tickWiggle(int now) {
        if (carried == null) {
            return;
        }
        Survivor v = survivors.get(carried);
        if (v == null || v.state != State.CARRIED || now >= v.wiggleUntil) {
            return;
        }
        v.wiggleTime += DT;
        Player p = Bukkit.getPlayer(v.id);
        if (v.wiggleTime >= WIGGLE_SECONDS) {
            org.bukkit.entity.LivingEntity by = carrier;
            release();
            v.state = State.INJURED;
            if (p != null) {
                p.setWalkSpeed(WALK);
            } else if (v.bot != null) {
                v.bot.hasteUntil = now() + 40;
                v.bot.lastThreat = now();
            }
            if (by instanceof Player k) {
                k.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 3, false, false));
            } else if (by != null && by.equals(bot)) {
                botStunUntil = now() + 60;
                bot.setAI(false);
            }
            broadcast(text(v.name + " 님이 몸부림쳐 빠져나왔습니다", NamedTextColor.GREEN));
            ctx.event("몸부림 탈출: " + v.name);
            score(v.id, SURV, 1500);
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
            if (v.locker >= 0) {
                lockers.get(v.locker).hidden = null;
                v.locker = -1;
            }
            v.state = State.DEAD;
            broadcast(text(v.name + " 님이 나갔습니다", NamedTextColor.GRAY));
        }
        moves.remove(id);
        checks.remove(id);
        handItem.remove(id);
        restore(p);
    }

    // ------------------------------------------------------------------ 표시

    /** 왼쪽 HUD: 발전기 수와 생존자 상태. */
    private void updateBoard() {
        List<Hud.Row> rows = new ArrayList<>();
        for (Survivor v : survivors.values()) {
            Hud.Icon icon = switch (v.state) {
                case HEALTHY -> Hud.Icon.HEALTHY;
                case INJURED -> Hud.Icon.INJURED;
                case DYING -> Hud.Icon.DYING;
                case CARRIED -> Hud.Icon.CARRIED;
                case HOOKED -> Hud.Icon.HOOKED;
                case DEAD -> Hud.Icon.DEAD;
                case ESCAPED -> Hud.Icon.ESCAPED;
            };
            rows.add(new Hud.Row(v.name, icon, v.hookStage));
        }
        boardRows = rows;
    }

    /** 액션바 한 줄: 왼쪽 아래 HUD + 가운데 진행 막대. 2틱마다 다시 보내 사라지지 않게 한다. */
    private void hud(int now) {
        int gensLeft = Math.max(0, required - doneCount);
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            Component bar = null;
            if (id.equals(killer)) {
                if (saw == Saw.REV || (saw == Saw.IDLE && sawCharge > 0)) {
                    bar = Hud.progress("saw", sawCharge / SAW_REV, NamedTextColor.RED);
                } else if (killerHoldKey != null) {
                    double needed = killerHoldKey.startsWith("gen:") ? s.kickSeconds() : s.palletBreakSeconds();
                    bar = Hud.progress("kick", killerHoldTicks / (needed * 20), NamedTextColor.RED);
                }
            } else {
                Survivor v = survivors.get(id);
                bar = v == null || !v.state.alive() ? null : activity(v, now);
            }
            int side = hudLeft.getOrDefault(id, Hud.DEFAULT_LEFT);
            TextComponent.Builder boardB = Component.text()
                    .append(Hud.board(boardRows, gensLeft, powered, side))
                    .append(perkHud(id, now, side));
            if (id.equals(killer)) {
                // 과부하 게이지: 차는 중엔 하늘색, 과부하 중엔 남은 시간이 파랗게 깜빡인다
                boolean on = overdriven(now);
                double ratio = on ? (overdriveUntil - now) / 400.0 : overdrive / OVERDRIVE_FULL;
                boardB.append(Hud.meter(ratio, on ? (now / 5 % 2 == 0 ? NamedTextColor.BLUE : NamedTextColor.AQUA)
                        : NamedTextColor.DARK_AQUA, side));
            }
            Component board = boardB.build();
            p.sendActionBar(bar == null ? board : Component.text().append(board).append(bar).build());
        }
    }

    /**
     * 오른쪽 아래 퍼크 마름모. 원작처럼 쿨타임은 빨간 빛이 아래에서 차오르고(다 차면 다시 씀),
     * 켜져 있는 효과는 남은 시간만큼 빨갛게 채워졌다가 줄어든다. 다 쓴 퍼크는 어둡게.
     */
    private Component perkHud(UUID id, int now, int side) {
        List<Perk> list = perkOrder.getOrDefault(id, List.of());
        Survivor v = survivors.get(id);
        List<net.kyori.adventure.text.format.TextColor> colors = new ArrayList<>();
        List<Float> fills = new ArrayList<>();
        for (Perk perk : list) {
            net.kyori.adventure.text.format.TextColor color = NamedTextColor.WHITE;
            float fill = -1f;
            if (v != null && perk == Perk.SPRINT_BURST && now < v.exhaustedUntil) {
                // 탈진 40초 (+달리는 3초): 빨간 빛이 차오른다
                int total = 60 + 20 * 40;
                fill = 1f - (v.exhaustedUntil - now) / (float) total;
            } else if (v != null && perk == Perk.DECISIVE_STRIKE) {
                if (v.dsUsed) {
                    color = NamedTextColor.DARK_GRAY;
                } else if (now < v.dsUntil) {
                    color = NamedTextColor.YELLOW;
                    fill = (v.dsUntil - now) / (20f * 60);
                }
            } else if (perk == Perk.POP && now < popUntil) {
                color = NamedTextColor.YELLOW;
                fill = (popUntil - now) / (20f * 45);
            } else if (v != null && perk == Perk.SELF_CARE && v.state == State.INJURED) {
                color = NamedTextColor.YELLOW;
            }
            colors.add(color);
            fills.add(fill);
        }
        return Hud.perks(list, colors, fills, side);
    }

    /** 짧은 알림은 화면 가운데 아래(부제목)에 잠깐 띄운다. 액션바는 HUD 가 쓰고 있다. */
    private static void notice(Player p, Component message) {
        p.showTitle(Title.title(Component.empty(), message,
                Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(300))));
    }

    /** 지금 하고 있는 일의 진행 막대. 없으면 null. */
    private Component activity(Survivor v, int now) {
        if (v.state == State.HOOKED) {
            return Hud.progress("hook", v.stageLeft / s.hookPhase(), NamedTextColor.RED);
        }
        if (v.state == State.DYING && helpers(v, Bukkit.getPlayer(v.id)).isEmpty()) {
            return Hud.progress("heal", v.bleedLeft / s.bleedSeconds(), NamedTextColor.DARK_RED);
        }
        if (v.state == State.DYING) {
            return Hud.progress("heal", v.heal / s.healSeconds(), NamedTextColor.WHITE);
        }
        if (v.state == State.CARRIED) {
            return Hud.progress("hook", v.wiggleTime / WIGGLE_SECONDS, NamedTextColor.YELLOW);
        }
        String key = active(holds.get(v.id), now);
        if (key == null || !v.active()) {
            if (v.deepWound > 0 && v.active()) {
                // 깊은 상처: 꿰매는 중이면 진행, 아니면 남은 시간
                return v.mend > 0 ? Hud.progress("heal", v.mend / MEND_SECONDS, NamedTextColor.WHITE)
                        : Hud.progress("heal", v.deepWound / DEEP_WOUND_SECONDS, NamedTextColor.DARK_RED);
            }
            return null;
        }
        if (key.startsWith("totem:")) {
            Totem t = totems.get(Integer.parseInt(key.substring(6)));
            return t.broken ? null : Hud.progress("kick", t.cleanse / CLEANSE_SECONDS, NamedTextColor.WHITE);
        }
        if (key.startsWith("chest:")) {
            Chest c = chests.get(Integer.parseInt(key.substring(6)));
            return c.opened ? null : Hud.progress("gate", c.search / CHEST_SECONDS, NamedTextColor.WHITE);
        }
        if (key.startsWith("gen:")) {
            Spot g = gens.get(Integer.parseInt(key.substring(4)));
            return g.done ? null : Hud.progress("gen", g.progress / s.repairSeconds(), NamedTextColor.WHITE);
        }
        if (key.startsWith("gate:")) {
            Spot g = gates.get(Integer.parseInt(key.substring(5)));
            return powered && !g.done ? Hud.progress("gate", g.progress / s.gateSeconds(), NamedTextColor.GOLD) : null;
        }
        if (key.startsWith("player:")) {
            Survivor other = survivors.get(UUID.fromString(key.substring(7)));
            if (other == null) {
                return null;
            }
            if (other.state == State.HOOKED) {
                return Hud.progress("rescue", other.rescue / s.rescueSeconds(), NamedTextColor.WHITE);
            }
            if (other.state == State.INJURED || other.state == State.DYING) {
                return Hud.progress("heal", other.heal / s.healSeconds(), NamedTextColor.WHITE);
            }
        }
        return null;
    }

    /** 부상, 빈사, 피격 때 화면 가장자리를 붉게. 개인 월드 경계의 경고 효과를 쓴다. */
    private void tint(int now) {
        for (Survivor v : survivors.values()) {
            Player p = Bukkit.getPlayer(v.id);
            if (p == null) {
                continue;
            }
            int level = now < flashUntil.getOrDefault(v.id, 0) ? 3
                    : v.state == State.DYING || v.state == State.CARRIED || v.state == State.HOOKED ? 2
                    : v.state == State.INJURED ? 1 : 0;
            if (level == tintLevel.getOrDefault(v.id, 0)) {
                continue;
            }
            tintLevel.put(v.id, level);
            if (level == 0) {
                p.setWorldBorder(null);
                continue;
            }
            org.bukkit.WorldBorder border = Bukkit.createWorldBorder();
            border.setCenter(p.getLocation());
            border.setSize(1000);
            border.setWarningDistance(switch (level) {
                case 1 -> 560;
                case 2 -> 900;
                default -> 2500;
            });
            p.setWorldBorder(border);
        }
    }

    private void flash(Player p) {
        flashUntil.put(p.getUniqueId(), now() + 8);
    }

    private void glow(Player p) {
        if (hookedTeam != null) {
            hookedTeam.addEntry(p.getName());
        }
        p.setGlowing(true);
    }

    private void unglow(Player p) {
        if (hookedTeam != null && hookedTeam.hasEntry(p.getName())) {
            hookedTeam.removeEntry(p.getName());
            if (playersTeam != null && !ended) {
                playersTeam.addEntry(p.getName());
            }
        }
        p.setGlowing(false);
    }

    /** 살인마 외형: 가면, 피 묻은 작업복과 장화, 조금 큰 몸집. */
    private void dressKiller(Player k) {
        k.getInventory().setHelmet(Models.outfit(EquipmentSlot.HEAD));
        k.getInventory().setChestplate(Models.outfit(EquipmentSlot.CHEST));
        k.getInventory().setLeggings(Models.outfit(EquipmentSlot.LEGS));
        k.getInventory().setBoots(Models.outfit(EquipmentSlot.FEET));
        addModifier(k, "scale", scaleKey, s.killerScale() - 1);
    }

    /** 원작의 '붉은 빛': 살인마가 보는 방향 바닥에 붉은 빛. 생존자에게만 보인다. */
    private void redStain(int now) {
        Player k = killerPlayer();
        if (k == null || now % 3 != 0 || moves.containsKey(killer)) {
            return;
        }
        Location feet = k.getLocation();
        Vector dir = feet.getDirection().setY(0);
        if (dir.lengthSquared() < 1e-4) {
            return;
        }
        dir.normalize();
        Particle.DustOptions red = new Particle.DustOptions(Color.fromRGB(200, 0, 0), 1.4f);
        for (Survivor v : survivors.values()) {
            Player p = Bukkit.getPlayer(v.id);
            if (p == null || !p.getWorld().equals(k.getWorld()) || p.getLocation().distanceSquared(feet) > 48 * 48) {
                continue;
            }
            for (double d = 1.2; d <= 4.2; d += 0.75) {
                Location at = feet.clone().add(dir.clone().multiply(d)).add(0, 0.08, 0);
                p.spawnParticle(Particle.DUST, at, 2, 0.12, 0, 0.12, 0, red);
            }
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

    private static Component progressBar(String title, double ratio, NamedTextColor color) {
        int filled = (int) Math.round(Math.min(1, ratio) * 20);
        return Component.text()
                .append(text(title + " ", NamedTextColor.GRAY))
                .append(text("▌".repeat(filled), color))
                .append(text("▌".repeat(20 - filled), NamedTextColor.DARK_GRAY))
                .build();
    }

    private TextDisplay label(Location block) {
        Location at = block.clone().add(0.5, 2.4, 0.5);
        return ctx.track(world.spawn(at, TextDisplay.class, d -> {
            d.setBillboard(Display.Billboard.CENTER);
            d.text(Component.empty());
        }));
    }

    private static void removeVisuals(Spot spot) {
        if (spot.label != null) {
            spot.label.remove();
            spot.label = null;
        }
        remove(spot.model);
        spot.model = null;
    }

    private static void remove(org.bukkit.entity.Entity entity) {
        if (entity != null) {
            entity.remove();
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

    /** 리소스팩 소리 (assets/blockdead/sounds.json). */
    private void custom(Location at, String key, SoundCategory category, float volume, float pitch) {
        for (UUID id : snapshots.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getWorld().equals(at.getWorld())) {
                p.playSound(at, "blockdead:" + key, category, volume, pitch);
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

    private void change(Location at, Material material) {
        Block block = at.getBlock();
        changed.putIfAbsent(block.getLocation(), block.getBlockData());
        block.setType(material, false);
    }

    private void unchange(Location at) {
        Block block = at.getBlock();
        BlockData original = changed.remove(block.getLocation());
        if (original != null) {
            block.setBlockData(original, false);
        }
    }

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

    private String palletKey(Block block) {
        for (int i = 0; i < pallets.size(); i++) {
            Pallet pallet = pallets.get(i);
            if (pallet.down && !pallet.broken && (sameBlock(pallet.gap, block)
                    || sameBlock(pallet.gap.clone().add(0, 1, 0), block))) {
                return "pallet:" + i;
            }
        }
        return null;
    }

    private int lockerAt(Block block) {
        for (int i = 0; i < lockers.size(); i++) {
            Location l = lockers.get(i).block;
            if (sameBlock(l, block) || sameBlock(l.clone().add(0, 1, 0), block)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean sameBlock(Location at, Block block) {
        return at.getBlockX() == block.getX() && at.getBlockY() == block.getY()
                && at.getBlockZ() == block.getZ() && block.getWorld().equals(at.getWorld());
    }

    private static boolean solid(Location at, int dx, int dz) {
        return at.clone().add(dx, 0, dz).getBlock().getType().isSolid();
    }

    private static double flat(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    private static Location average(List<Location> list) {
        if (list.isEmpty()) {
            return null;
        }
        double x = 0;
        double y = 0;
        double z = 0;
        for (Location l : list) {
            x += l.getX();
            y += l.getY();
            z += l.getZ();
        }
        return new Location(list.getFirst().getWorld(), x / list.size() + 0.5, y / list.size(), z / list.size() + 0.5);
    }

    /** 모델의 앞면(북쪽, -Z)이 맵 가운데를 보도록 하는 회전각. 90도 단위. */
    private static boolean escaped(Location at, Spot gate, double radius) {
        if (gate.exit == null) {
            return at.distanceSquared(gate.center()) <= radius;
        }
        return at.distanceSquared(gate.exit) <= radius || at.distanceSquared(gate.door) <= 2.25;
    }

    /** 레버 근처 담장의 철창 문을 걷어 내고, 문 너머를 탈출 지점으로 정한다. */
    private void openDoor(Spot gate) {
        List<Location> bars = new ArrayList<>();
        Location lever = gate.block;
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                for (int dy = 0; dy <= 4; dy++) {
                    Location at = lever.clone().add(dx, dy, dz);
                    if (at.getBlock().getType() == Material.IRON_BARS) {
                        bars.add(at);
                    }
                }
            }
        }
        if (bars.isEmpty()) {
            return;
        }
        double x = 0;
        double z = 0;
        for (Location bar : bars) {
            change(bar, Material.AIR);
            x += bar.getX() + 0.5;
            z += bar.getZ() + 0.5;
        }
        Location door = new Location(lever.getWorld(), x / bars.size(), lever.getY(), z / bars.size());
        Vector out = new Vector(door.getX() - (lever.getX() + 0.5), 0, door.getZ() - (lever.getZ() + 0.5));
        // 문은 담장을 따라 놓이므로 바깥은 레버에서 문으로 가는 방향의 큰 축이다.
        out = Math.abs(out.getX()) >= Math.abs(out.getZ())
                ? new Vector(Math.signum(out.getX()), 0, 0) : new Vector(0, 0, Math.signum(out.getZ()));
        gate.door = door;
        gate.exit = door.clone().add(out.multiply(4));
        sound(door, Sound.BLOCK_IRON_DOOR_OPEN, 2f, 0.5f);
        sound(door, Sound.BLOCK_PISTON_CONTRACT, 1.5f, 0.6f);
    }

    /** 앞(나오는 쪽)이 막히지 않은 방향 중 맵 가운데를 가장 잘 보는 쪽. */
    private float openFacing(Location block) {
        float base = facing(block);
        double[] tries = {0, Math.PI / 2, -Math.PI / 2, Math.PI};
        for (double turn : tries) {
            double angle = base + turn;
            int dx = (int) Math.round(-Math.sin(angle));
            int dz = (int) Math.round(-Math.cos(angle));
            Location front = block.clone().add(dx, 0, dz);
            if (!front.getBlock().getType().isSolid() && !front.clone().add(0, 1, 0).getBlock().getType().isSolid()) {
                return (float) angle;
            }
        }
        return base;
    }

    private float facing(Location block) {
        if (arenaCenter == null) {
            return 0f;
        }
        double dx = arenaCenter.getX() - (block.getX() + 0.5);
        double dz = arenaCenter.getZ() - (block.getZ() + 0.5);
        double angle = Math.atan2(-dx, -dz);
        return (float) (Math.round(angle / (Math.PI / 2)) * (Math.PI / 2));
    }

    /** key 를 지금 우클릭으로 유지 중인, 움직일 수 있는 생존자들. 스킬 체크에 실패한 직후는 빠진다. */
    private List<Player> holders(String key, UUID except) {
        int now = now();
        List<Player> list = new ArrayList<>();
        for (Survivor v : survivors.values()) {
            if (!v.active() || v.id.equals(except) || penaltyUntil.getOrDefault(v.id, 0) > now
                    || !key.equals(active(holds.get(v.id), now))) {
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

    private static double rate(int people) {
        return people * Math.max(0.1, 1 - 0.15 * (people - 1));
    }

    /** 갈고리 앞, 땅에서 무릎 높이쯤 떠서 어깨에 갈고리가 걸리는 자리. 몸은 바깥을 본다. */
    private Location hookSpot(int index) {
        float a = hookYaw.get(index);
        // 갈고리 바로 앞 가운데, 바깥으로 1.4칸 (갈고리가 등 뒤로 꿰뚫는 자리)
        Location at = hooks.get(index).clone().add(0.5 - Math.sin(a) * 1.4, -0.72, 0.5 - Math.cos(a) * 1.4);
        at.setYaw((float) Math.toDegrees(Math.PI - a));
        at.setPitch(0f);
        return at;
    }

    /** 공중에 떠 있게 한다 (매달림, 업힘). 비행 속도 0 이라 움직이지 못한다. */
    private static void hang(Player p) {
        p.setAllowFlight(true);
        p.setFlying(true);
        p.setFlySpeed(0f);
        p.setWalkSpeed(0f);
    }

    private static void unhang(Player p) {
        p.setFlying(false);
        p.setAllowFlight(false);
        p.setFlySpeed(0.1f);
    }

    /** 관전을 시작할 자리: 맵 가운데 위에서 내려다본다. */
    Location spectateFrom() {
        Location at = arena.location(Arena.Kind.KILLER);
        if (at == null) {
            return null;
        }
        Location from = at.clone().add(0, 14, 10);
        from.setPitch(50f);
        from.setYaw(180f);
        return from;
    }

    private Player killerPlayer() {
        return killer == null ? null : Bukkit.getPlayer(killer);
    }

    private float killerWalk() {
        // 피할 수 없는 죽음: 4% 빠르게
        return (float) Math.min(1.0, WALK * s.killerSpeed() * (noedActive ? 1.04 : 1.0));
    }

    private void clearEffects(Player p) {
        unhang(p);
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
