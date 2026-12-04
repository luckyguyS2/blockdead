package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.ModuleContext;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;

import static net.kyori.adventure.text.Component.text;

/**
 * 모닥불 로비. 원작 메인 화면처럼 숲속 모닥불 둘레 통나무에 앉으면 생존자 준비,
 * 어둠 속 제단에 서면 살인마 준비. 둘 다 있으면 카운트다운 뒤 자동으로 경기를 시작한다.
 */
final class Lobby {

    /** 로비 설정 (game.yml 의 lobby). */
    record Config(boolean auto, boolean sendOnJoin, int countdown, int fullCountdown, String map) {
        static Config from(YamlConfiguration c) {
            return new Config(
                    c.getBoolean("lobby.auto", true),
                    c.getBoolean("lobby.send-on-join", true),
                    Math.max(3, c.getInt("lobby.countdown-seconds", 10)),
                    Math.max(2, c.getInt("lobby.full-countdown-seconds", 5)),
                    c.getString("lobby.map", "rustyard"));
        }
    }

    /** 경기를 시작해 달라는 부탁. 실패하면 이유를 돌려준다. */
    interface Starter {
        String start(String map, Player killer, List<Player> survivors);

        boolean busy(UUID id);

        boolean matchRunning();

        Location spectateFrom();
    }

    static final int CX = 72;
    static final int CZ = -320;
    static final int FLOOR = 64;
    /** 통나무 자리 (모닥불 기준). 앉는 높이는 통나무 윗면. */
    private static final double[][] SEATS = {{-3.0, 0.9}, {3.0, 0.9}, {-1.0, 2.85}, {1.0, 2.85}};
    private static final int ALTAR_Z = -10;
    private static final int WATCH_Z = 11;
    private static final int RADIUS = 17;

    private final ModuleContext ctx;
    private final Starter starter;
    private final Path file;
    private Config config;
    private boolean built;

    private final Set<UUID> inside = new LinkedHashSet<>();
    private final Map<UUID, PlayerSnapshot> snapshots = new HashMap<>();
    private final UUID[] seated = new UUID[SEATS.length];
    private final ItemDisplay[] chairs = new ItemDisplay[SEATS.length];
    private final Set<UUID> watching = new HashSet<>();
    private UUID killer;
    private int countdown = -1;
    private boolean starting;
    private TextDisplay board;
    private int boardUntil;
    private final List<TextDisplay> labels = new ArrayList<>();
    private final NamespacedKey scaleKey;
    private final BossBar bar = BossBar.bossBar(text("모닥불"), 0f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);

    Lobby(ModuleContext ctx, Starter starter) {
        this.ctx = ctx;
        this.starter = starter;
        this.file = ctx.dataFolder().resolve("lobby.yml");
        this.scaleKey = new NamespacedKey(ctx.plugin(), "lobby_scale");
    }

    void load(Config config) throws IOException {
        this.config = config;
        YamlConfiguration yaml = new YamlConfiguration();
        if (Files.exists(file)) {
            try {
                yaml.load(file.toFile());
            } catch (org.bukkit.configuration.InvalidConfigurationException error) {
                throw new IOException(error);
            }
        }
        built = yaml.getBoolean("built", false);
    }

    boolean built() {
        return built && world() != null;
    }

    Config config() {
        return config;
    }

    void setAuto(boolean auto) throws IOException {
        config = new Config(auto, config.sendOnJoin(), config.countdown(), config.fullCountdown(), config.map());
    }

    private static World world() {
        return Bukkit.getWorld(MapWorld.WORLD);
    }

    /** 켜질 때: 의자와 글자를 놓고 매 1/4초 확인을 돈다. */
    void start() {
        ctx.runTimer(this::tick, 5, 5);
        if (built()) {
            decorate();
        }
    }

    // ------------------------------------------------------------------ 짓기

    void build() throws IOException {
        World world = world();
        if (world == null) {
            throw new IOException("맵 월드가 없습니다");
        }
        Random random = new Random();
        Blocks b = new Blocks(world, CX, FLOOR, CZ, 0, false, 1, random);
        int r = 34;
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                for (int y = 1; y <= 22; y++) {
                    if (!b.air(x, y, z)) {
                        b.set(x, y, z, "air");
                    }
                }
                double d = Math.hypot(x, z);
                String top;
                if (d < 2.5) {
                    top = "coarse_dirt";
                } else if (d < 6) {
                    top = b.pick("dirt_path", "coarse_dirt", "podzol", "dirt_path");
                } else {
                    top = b.pick("grass_block", "podzol", "coarse_dirt", "grass_block", "moss_block");
                }
                b.set(x, 0, z, top);
                b.set(x, -1, z, "dirt");
                b.set(x, -2, z, "dirt");
            }
        }
        // 모닥불과 둘레 돌
        b.set(0, 1, 0, "campfire[lit=true,signal_fire=false]");
        for (int[] s : new int[][] {{-1, -1}, {0, -1}, {1, -1}, {-1, 0}, {1, 0}, {-1, 1}, {0, 1}, {1, 1}}) {
            b.set(s[0], 1, s[1], b.pick("cobblestone_slab[type=bottom]", "mossy_cobblestone_slab[type=bottom]",
                    "andesite_slab[type=bottom]"));
        }
        // 통나무 의자: 서쪽, 동쪽 (z 방향), 남쪽 (x 방향 세 칸)
        for (int z = 0; z <= 1; z++) {
            b.set(-3, 1, z, "stripped_spruce_log[axis=z]");
            b.set(3, 1, z, "stripped_spruce_log[axis=z]");
        }
        for (int x = -1; x <= 1; x++) {
            b.set(x, 1, 3, "spruce_log[axis=x]");
        }
        // 살인마 제단: 북쪽 어둠 속 3x3 판, 뒤에 녹슨 갈고리
        for (int x = -1; x <= 1; x++) {
            for (int z = ALTAR_Z - 1; z <= ALTAR_Z + 1; z++) {
                b.set(x, 0, z, b.pick("polished_blackstone_bricks", "cracked_polished_blackstone_bricks"));
            }
        }
        b.set(0, 0, ALTAR_Z, "chiseled_polished_blackstone");
        for (int y = 1; y <= 4; y++) {
            b.set(0, y, ALTAR_Z - 3, "stripped_dark_oak_log");
        }
        b.set(0, 5, ALTAR_Z - 3, "dark_oak_log[axis=z]");
        b.set(0, 5, ALTAR_Z - 2, "dark_oak_log[axis=z]");
        b.set(0, 4, ALTAR_Z - 1, "iron_chain");
        b.set(0, 5, ALTAR_Z - 1, "iron_chain");
        b.set(-1, 1, ALTAR_Z - 2, "redstone_wire");
        b.set(1, 0, ALTAR_Z + 2, "redstone_block");
        b.set(-2, 1, ALTAR_Z - 1, "redstone_wire");
        b.set(0, 6, ALTAR_Z - 3, "light[level=6]");
        // 관전 자리: 남쪽 쓰러진 나무
        for (int x = -2; x <= 2; x++) {
            b.set(x, 1, WATCH_Z, "dark_oak_log[axis=x]");
        }
        b.set(3, 1, WATCH_Z, "dark_oak_log[axis=y]");
        b.set(3, 2, WATCH_Z, "dark_oak_log[axis=y]");
        // 둘레 숲과 보이지 않는 울타리
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                double d = Math.hypot(x, z);
                if (Math.abs(d - RADIUS) < 0.7) {
                    for (int y = 1; y <= 4; y++) {
                        b.set(x, y, z, "barrier");
                    }
                }
            }
        }
        for (int x = -r + 2; x <= r - 2; x += 2) {
            for (int z = -r + 2; z <= r - 2; z += 2) {
                double d = Math.hypot(x, z);
                if (d < RADIUS - 2.5 || d > r - 1 || !b.chance(d < RADIUS + 3 ? 0.7 : 0.45)) {
                    continue;
                }
                int tx = x + b.between(-1, 1);
                int tz = z + b.between(-1, 1);
                if (!b.air(tx, 1, tz)) {
                    continue;
                }
                if (b.chance(0.4)) {
                    deadTree(b, tx, tz, b.between(6, 11));
                } else {
                    pine(b, tx, tz, b.between(9, 16));
                }
            }
        }
        for (int i = 0; i < 40; i++) {
            int x = b.between(-RADIUS + 2, RADIUS - 2);
            int z = b.between(-RADIUS + 2, RADIUS - 2);
            double d = Math.hypot(x, z);
            if (d > 6 && d < RADIUS - 1 && b.air(x, 1, z) && Math.abs(z - ALTAR_Z) > 2 && Math.abs(z - WATCH_Z) > 1) {
                b.set(x, 1, z, b.pick("short_grass", "fern", "dead_bush", "short_grass"));
            }
        }
        Biome fog = MapWorld.fogBiome();
        if (fog != null) {
            for (int x = -r; x <= r; x += 4) {
                for (int z = -r; z <= r; z += 4) {
                    for (int y = FLOOR - 4; y <= FLOOR + 28; y += 4) {
                        world.setBiome(CX + x, y, CZ + z, fog);
                    }
                }
            }
        }
        built = true;
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("built", true);
        yaml.save(file.toFile());
        decorate();
    }

    private static void pine(Blocks b, int x, int z, int height) {
        for (int y = 1; y <= height; y++) {
            b.set(x, y, z, "spruce_log");
        }
        for (int y = 4; y <= height + 1; y++) {
            int radius = Math.max(0, (height + 1 - y) / 3);
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) > radius + 1 || (dx == 0 && dz == 0 && y <= height)) {
                        continue;
                    }
                    if (b.air(x + dx, y, z + dz) && b.chance(0.85)) {
                        b.set(x + dx, y, z + dz, "spruce_leaves[persistent=true]");
                    }
                }
            }
        }
    }

    private static void deadTree(Blocks b, int x, int z, int height) {
        for (int y = 1; y <= height; y++) {
            b.set(x, y, z, "dark_oak_log");
        }
        for (int i = 0; i < 3; i++) {
            int y = b.between(height / 2, height);
            boolean alongX = b.chance(0.5);
            int s = b.chance(0.5) ? 1 : -1;
            b.set(x + (alongX ? s : 0), y, z + (alongX ? 0 : s), "dark_oak_log[axis=" + (alongX ? "x" : "z") + "]");
        }
    }

    /** 의자(보이지 않는 탈것)와 안내 글자를 놓는다. 모듈이 꺼질 때 같이 치워진다. */
    private void decorate() {
        World world = world();
        if (world == null) {
            return;
        }
        for (int i = 0; i < SEATS.length; i++) {
            if (chairs[i] != null && chairs[i].isValid()) {
                continue;
            }
            Location at = new Location(world, CX + 0.5 + SEATS[i][0], FLOOR + 2.0, CZ + 0.5 + SEATS[i][1]);
            chairs[i] = ctx.track(world.spawn(at, ItemDisplay.class, d -> d.setPersistent(false)));
        }
        labels.forEach(Entity::remove);
        labels.clear();
        label(world, 0, 3.2, 4.4, text("생존자", NamedTextColor.WHITE).append(text("  통나무 우클릭", NamedTextColor.GRAY)));
        label(world, 0, 3.6, ALTAR_Z, text("살인마", NamedTextColor.RED).append(text("  위에 서기", NamedTextColor.GRAY)));
        label(world, 0, 2.6, WATCH_Z, text("관전", NamedTextColor.AQUA).append(text("  우클릭", NamedTextColor.GRAY)));
    }

    private void label(World world, double x, double y, double z, Component line) {
        Location at = new Location(world, CX + 0.5 + x, FLOOR + y, CZ + 0.5 + z);
        labels.add(ctx.track(world.spawn(at, TextDisplay.class, d -> {
            d.text(line);
            d.setBillboard(Display.Billboard.CENTER);
            d.setPersistent(false);
            d.setShadowed(true);
            d.setBackgroundColor(org.bukkit.Color.fromARGB(80, 0, 0, 0));
        })));
    }

    // ------------------------------------------------------------------ 들어오고 나가기

    boolean inside(UUID id) {
        return inside.contains(id);
    }

    Location spawn() {
        return new Location(world(), CX + 0.5, FLOOR + 1, CZ + 7.5, 180f, 5f);
    }

    void enter(Player p) {
        if (!built()) {
            p.sendMessage(text("[BD] 로비가 아직 없습니다. OP 가 /bd lobby build 로 지어야 합니다.", NamedTextColor.RED));
            return;
        }
        UUID id = p.getUniqueId();
        if (starter.busy(id)) {
            return;
        }
        watching.remove(id);
        if (!inside.contains(id)) {
            boolean alreadyHere = p.getWorld().equals(world())
                    && p.getLocation().distanceSquared(new Location(world(), CX, FLOOR + 1, CZ)) < 40 * 40;
            if (!alreadyHere) {
                snapshots.put(id, PlayerSnapshot.take(p));
            }
            inside.add(id);
        }
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        p.getInventory().clear();
        p.getInventory().setItem(8, PerkMenu.book());
        p.setGameMode(GameMode.ADVENTURE);
        p.setFoodLevel(20);
        p.setSaturation(20);
        p.setFireTicks(0);
        p.teleport(spawn());
        p.showBossBar(bar);
        p.showTitle(Title.title(text("모닥불", NamedTextColor.GOLD),
                text("통나무에 앉으면 생존자, 북쪽 제단에 서면 살인마 · 준비물(책)로 퍼크 고르기", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(600))));
        if (starter.matchRunning()) {
            p.sendMessage(text("[BD] 경기가 진행 중입니다. 남쪽 쓰러진 나무를 우클릭하면 관전할 수 있습니다.",
                    NamedTextColor.GRAY));
        }
    }

    /** 로비를 떠나 원래 자리로. */
    void leave(Player p) {
        UUID id = p.getUniqueId();
        if (!inside.remove(id)) {
            return;
        }
        unseat(id);
        if (id.equals(killer)) {
            clearKiller(p);
        }
        watching.remove(id);
        p.hideBossBar(bar);
        Music.stop(p);
        PlayerSnapshot snap = snapshots.remove(id);
        if (snap != null) {
            snap.restore(p, null);
        } else {
            p.getInventory().clear();
            p.setGameMode(Bukkit.getDefaultGameMode());
            p.teleport(Bukkit.getWorlds().getFirst().getSpawnLocation());
        }
    }

    /** 나갈 때는 가진 것을 바로 돌려준다 (서버가 꺼져도 물건을 잃지 않게). */
    void quit(Player p) {
        if (inside.contains(p.getUniqueId())) {
            leave(p);
        }
    }

    /** 모듈이 꺼질 때: 모두 원래대로 돌려놓는다. 다시 켜지면 들어오게 한다. */
    void close() {
        for (UUID id : new ArrayList<>(inside)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && !starter.busy(id)) {
                leave(p);
            }
        }
        Bukkit.getOnlinePlayers().forEach(p -> p.hideBossBar(bar));
    }

    // ------------------------------------------------------------------ 앉기, 제단, 관전

    /** 로비 안에서 우클릭한 블록. 처리했으면 true. */
    boolean onClick(Player p, Block block) {
        if (!inside.contains(p.getUniqueId()) || starter.busy(p.getUniqueId()) || block == null) {
            return false;
        }
        int dx = block.getX() - CX;
        int dz = block.getZ() - CZ;
        if (block.getY() != FLOOR + 1) {
            return false;
        }
        if ((Math.abs(dx) == 3 && (dz == 0 || dz == 1)) || (dz == 3 && Math.abs(dx) <= 1)) {
            sit(p, block);
            return true;
        }
        if (dz == WATCH_Z && dx >= -2 && dx <= 3) {
            watch(p);
            return true;
        }
        return false;
    }

    private void sit(Player p, Block block) {
        UUID id = p.getUniqueId();
        if (id.equals(killer)) {
            clearKiller(p);
        }
        int best = -1;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < SEATS.length; i++) {
            if (seated[i] != null && !seated[i].equals(id)) {
                continue;
            }
            double ddx = CX + 0.5 + SEATS[i][0] - (block.getX() + 0.5);
            double ddz = CZ + 0.5 + SEATS[i][1] - (block.getZ() + 0.5);
            double d = ddx * ddx + ddz * ddz;
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
        }
        if (best < 0) {
            p.sendActionBar(text("자리가 다 찼습니다 (생존자 4명)", NamedTextColor.RED));
            return;
        }
        unseat(id);
        decorate();
        seated[best] = id;
        Location face = p.getLocation();
        face.setYaw(yawTo(CX + 0.5 + SEATS[best][0], CZ + 0.5 + SEATS[best][1]));
        face.setPitch(10f);
        p.teleport(face);
        chairs[best].addPassenger(p);
        p.playSound(p, Sound.BLOCK_WOOD_STEP, SoundCategory.PLAYERS, 1f, 0.8f);
        p.showTitle(Title.title(Component.empty(), text("생존자로 준비됨 · 웅크리기로 일어나기", NamedTextColor.GREEN),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(2), Duration.ofMillis(400))));
    }

    /** 자리에서 모닥불을 보는 방향. */
    private static float yawTo(double fromX, double fromZ) {
        double dx = CX + 0.5 - fromX;
        double dz = CZ + 0.5 - fromZ;
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private void unseat(UUID id) {
        for (int i = 0; i < seated.length; i++) {
            if (id.equals(seated[i])) {
                seated[i] = null;
                if (chairs[i] != null && chairs[i].isValid()) {
                    chairs[i].eject();
                }
            }
        }
    }

    /** 의자에서 내려왔을 때 (웅크리기). */
    void onDismount(Player p, Entity vehicle) {
        if (starting) {
            return;
        }
        for (int i = 0; i < chairs.length; i++) {
            if (vehicle.equals(chairs[i]) && p.getUniqueId().equals(seated[i])) {
                seated[i] = null;
                p.sendActionBar(text("준비 취소", NamedTextColor.GRAY));
            }
        }
    }

    private void watch(Player p) {
        if (!starter.matchRunning()) {
            p.sendActionBar(text("지금은 진행 중인 경기가 없습니다", NamedTextColor.GRAY));
            return;
        }
        Location from = starter.spectateFrom();
        if (from == null) {
            return;
        }
        UUID id = p.getUniqueId();
        unseat(id);
        if (id.equals(killer)) {
            clearKiller(p);
        }
        watching.add(id);
        p.hideBossBar(bar);
        Music.stop(p);
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(from);
        p.sendMessage(text("[BD] 관전 중입니다. 숫자 키로 사람을 골라 볼 수 있고, /bd lobby 로 돌아옵니다.",
                NamedTextColor.GRAY));
    }

    private boolean onAltar(Player p) {
        Location at = p.getLocation();
        return p.getWorld().equals(world()) && !p.isInsideVehicle()
                && Math.abs(at.getX() - (CX + 0.5)) <= 1.6 && Math.abs(at.getZ() - (CZ + 0.5 + ALTAR_Z)) <= 1.6
                && Math.abs(at.getY() - (FLOOR + 1)) < 1.2;
    }

    private void setKiller(Player p) {
        killer = p.getUniqueId();
        p.getInventory().setHelmet(Models.outfit(EquipmentSlot.HEAD));
        p.getInventory().setChestplate(Models.outfit(EquipmentSlot.CHEST));
        p.getInventory().setLeggings(Models.outfit(EquipmentSlot.LEGS));
        p.getInventory().setBoots(Models.outfit(EquipmentSlot.FEET));
        p.getInventory().setItemInMainHand(Models.killerHands());
        p.getInventory().setItemInOffHand(Models.tool("killer_saw_off", "전기톱", false));
        AttributeInstance scale = p.getAttribute(Attribute.SCALE);
        if (scale != null && scale.getModifier(scaleKey) == null) {
            scale.addModifier(new AttributeModifier(scaleKey, 0.12, AttributeModifier.Operation.ADD_NUMBER,
                    EquipmentSlotGroup.ANY));
        }
        p.playSound(p, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 1f, 0.7f);
        p.showTitle(Title.title(Component.empty(), text("살인마로 준비됨 · 제단에서 내려오면 취소", NamedTextColor.RED),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(2), Duration.ofMillis(400))));
    }

    private void clearKiller(Player p) {
        if (p != null) {
            p.getInventory().clear(); // 로비에서는 가진 것이 없다. 제단의 전기톱과 옷을 모두 치운다.
            AttributeInstance scale = p.getAttribute(Attribute.SCALE);
            if (scale != null) {
                scale.removeModifier(scaleKey);
            }
        }
        killer = null;
    }

    // ------------------------------------------------------------------ 매 1/4초

    private void tick() {
        inside.removeIf(id -> Bukkit.getPlayer(id) == null);
        for (int i = 0; i < seated.length; i++) {
            Player p = seated[i] == null ? null : Bukkit.getPlayer(seated[i]);
            if (seated[i] != null && (p == null || !p.isInsideVehicle() || !inside.contains(seated[i]))) {
                seated[i] = null;
            }
        }
        Player k = killer == null ? null : Bukkit.getPlayer(killer);
        if (killer != null && (k == null || !inside.contains(killer) || starter.busy(killer) || !onAltar(k))) {
            clearKiller(k);
            if (k != null && inside.contains(k.getUniqueId()) && !starter.busy(k.getUniqueId())) {
                k.sendActionBar(text("살인마 준비 취소", NamedTextColor.GRAY));
            }
        }
        for (UUID id : inside) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || starter.busy(id) || watching.contains(id)) {
                continue;
            }
            Music.play(p, "music.lobby", 0.55f, false);
            if (id.equals(killer)) {
                continue;
            }
            if (onAltar(p)) {
                if (killer == null) {
                    setKiller(p);
                } else {
                    p.sendActionBar(text("이미 살인마가 있습니다", NamedTextColor.RED));
                }
            }
            if (p.getFoodLevel() < 20) {
                p.setFoodLevel(20);
            }
            if (!PerkMenu.isBook(p.getInventory().getItem(8))) {
                p.getInventory().setItem(8, PerkMenu.book());
            }

        }
        if (board != null && Bukkit.getCurrentTick() > boardUntil) {
            board.remove();
            board = null;
        }
        countdown();
    }

    private void countdown() {
        List<Player> survivors = new ArrayList<>();
        for (UUID id : seated) {
            Player p = id == null ? null : Bukkit.getPlayer(id);
            if (p != null) {
                survivors.add(p);
            }
        }
        Player k = killer == null ? null : Bukkit.getPlayer(killer);
        boolean running = starter.matchRunning();
        boolean ready = config.auto() && !running && k != null && !survivors.isEmpty();
        String status;
        float progress;
        if (running) {
            status = "경기 진행 중 · 남쪽 쓰러진 나무에서 관전";
            progress = 1f;
            countdown = -1;
        } else if (!ready) {
            if (countdown >= 0) {
                inside.forEach(id -> {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) {
                        p.playSound(p, Sound.BLOCK_FIRE_EXTINGUISH, SoundCategory.PLAYERS, 0.6f, 1.2f);
                    }
                });
            }
            countdown = -1;
            status = "살인마 " + (k == null ? 0 : 1) + "/1 · 생존자 " + survivors.size() + "/4"
                    + (config.auto() ? " · 준비를 기다리는 중" : " · 자동 시작 꺼짐");
            progress = (survivors.size() + (k == null ? 0 : 1)) / 5f;
        } else {
            int full = survivors.size() == SEATS.length ? config.fullCountdown() * 20 : config.countdown() * 20;
            if (countdown < 0 || countdown > full) {
                countdown = full;
            } else {
                countdown -= 5;
            }
            int seconds = (int) Math.ceil(countdown / 20.0);
            status = seconds + "초 뒤 시작 · 살인마 " + k.getName() + " · 생존자 " + survivors.size() + "명";
            progress = Math.max(0, Math.min(1, countdown / (float) full));
            if (countdown % 20 == 0 && seconds <= 3 && seconds > 0) {
                inside.forEach(id -> {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) {
                        p.playSound(p, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 1f, 1f);
                    }
                });
            }
            if (countdown <= 0) {
                countdown = -1;
                begin(k, survivors);
                return;
            }
        }
        bar.name(text(status, running ? NamedTextColor.GRAY : NamedTextColor.WHITE));
        bar.progress(progress);
        bar.color(countdown >= 0 ? BossBar.Color.RED : BossBar.Color.WHITE);
        for (UUID id : inside) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                continue;
            }
            if (starter.busy(id) || watching.contains(id)) {
                p.hideBossBar(bar);
            } else {
                p.showBossBar(bar);
            }
        }
    }

    private void begin(Player k, List<Player> survivors) {
        starting = true;
        try {
            clearKiller(k);
            for (Player p : survivors) {
                unseat(p.getUniqueId());
            }
            String problem = starter.start(config.map(), k, survivors);
            if (problem != null) {
                inside.forEach(id -> {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) {
                        p.sendMessage(text("[BD] 시작하지 못했습니다: " + problem, NamedTextColor.RED));
                    }
                });
            }
        } finally {
            starting = false;
        }
    }

    /** 경기가 끝났을 때: 관전하던 사람을 데려오고 모닥불 위에 결과를 띄운다. */
    void finished(List<Component> lines) {
        for (UUID id : new ArrayList<>(watching)) {
            Player p = Bukkit.getPlayer(id);
            watching.remove(id);
            if (p != null && inside.contains(id)) {
                p.setGameMode(GameMode.ADVENTURE);
                p.teleport(spawn());
            }
        }
        World world = world();
        if (world == null || !built() || lines.isEmpty()) {
            return;
        }
        if (board != null) {
            board.remove();
        }
        Component all = Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), lines);
        board = ctx.track(world.spawn(new Location(world, CX + 0.5, FLOOR + 3.4, CZ + 0.5), TextDisplay.class, d -> {
            d.text(all);
            d.setBillboard(Display.Billboard.CENTER);
            d.setPersistent(false);
            d.setShadowed(true);
            d.setBackgroundColor(org.bukkit.Color.fromARGB(140, 0, 0, 0));
        }));
        boardUntil = Bukkit.getCurrentTick() + 20 * 120;
    }

    /** 관전에서 돌아올 때. */
    boolean watching(UUID id) {
        return watching.contains(id);
    }
}
