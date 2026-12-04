package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.GameModule;
import io.github.luckyguys2.blockdead.api.ModuleContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;

/** 게임 모듈의 시작점. 명령어와 이벤트를 받아 경기(Match)로 넘긴다. */
public final class BlockDeadGame implements GameModule, Listener {

    private static final String ADMIN = "blockdead.admin";

    private ModuleContext context;
    private YamlConfiguration messages = new YamlConfiguration();
    private Settings settings;
    private ArenaStore arenas;
    private final Set<UUID> queue = new LinkedHashSet<>();
    private final Map<String, String> editing = new HashMap<>();
    private Match match;
    private ResourcePack pack;
    private Lobby lobby;
    /** 사람마다 HUD 왼쪽 거리 (/bd hud). hud.yml 에 저장. */
    private final Map<UUID, Integer> hudLeft = new HashMap<>();

    @Override
    public void enable(ModuleContext context) throws Exception {
        this.context = context;
        this.arenas = new ArenaStore(context.dataFolder());
        this.pack = new ResourcePack(context);
        this.lobby = new Lobby(context, new Lobby.Starter() {
            @Override
            public String start(String map, Player killer, List<Player> survivors) {
                return startMatch(map, killer, survivors);
            }

            @Override
            public boolean busy(UUID id) {
                return match != null && match.involves(id);
            }

            @Override
            public boolean matchRunning() {
                return match != null;
            }

            @Override
            public Location spectateFrom() {
                return match == null ? null : match.spectateFrom();
            }
        });
        reload();
        context.listen(this);
        setupMapWorld();
        lobby.start();
        context.runTimer(Music::tickPreviews, 2, 2);
        if (lobby.config().sendOnJoin() && lobby.built()) {
            context.runLater(() -> Bukkit.getOnlinePlayers().forEach(lobby::enter), 20);
        }
        context.event("게임 모듈 켜짐");
    }

    /** 안개 데이터팩을 깔고 맵 전용 월드를 켠다. 실패해도 게임은 돌아간다. */
    private void setupMapWorld() {
        try {
            boolean changed = MapWorld.installPack();
            fogReady = MapWorld.fogBiome() != null;
            if (changed || !fogReady) {
                fogNote = "안개 데이터팩을 깔았습니다. 서버를 한 번 껐다 켜면 맵에 안개가 생깁니다.";
                context.plugin().getLogger().warning(fogNote);
            }
        } catch (Exception error) {
            context.report("안개 데이터팩 설치", error);
        }
        try {
            org.bukkit.World world = MapWorld.open(context);
            if (world != null && fogReady) {
                Rustyard.paintBiome(world);
            }
            context.plugin().getLogger().info("맵 월드 " + MapWorld.WORLD + " 준비됨, 안개 " + (fogReady ? "있음" : "없음"));
        } catch (Exception error) {
            context.report("맵 월드 열기", error);
        }
    }

    private boolean fogReady;
    private String fogNote;

    @Override
    public void disable() {
        if (match != null) {
            match.stop("업데이트로 경기를 중단했습니다");
        }
        if (lobby != null) {
            lobby.close();
        }
        pack.close();
        context.event("게임 모듈 꺼짐");
    }

    @Override
    public void reload() throws IOException, InvalidConfigurationException {
        messages = loadYaml("messages.yml");
        YamlConfiguration game = loadYaml("game.yml");
        settings = Settings.from(game);
        arenas.load();
        hudLeft.clear();
        YamlConfiguration hud = loadOptional("hud.yml");
        for (String key : hud.getKeys(false)) {
            try {
                hudLeft.put(UUID.fromString(key), hud.getInt(key));
            } catch (IllegalArgumentException ignored) {
                // 잘못된 줄은 건너뛴다.
            }
        }
        pack.load(game.getBoolean("resource-pack.enabled", true), game.getBoolean("resource-pack.required", false));
        lobby.load(Lobby.Config.from(game));
        Perk.load(context.dataFolder());
    }

    private YamlConfiguration loadYaml(String name) throws IOException, InvalidConfigurationException {
        Path file = context.dataFolder().resolve(name);
        if (Files.notExists(file)) {
            Files.createDirectories(file.getParent());
            try (InputStream defaults = BlockDeadGame.class.getClassLoader().getResourceAsStream(name)) {
                if (defaults == null) {
                    throw new IOException("기본 " + name + " 이 없습니다.");
                }
                Files.copy(defaults, file);
            }
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        return yaml;
    }

    private YamlConfiguration loadOptional(String name) throws IOException, InvalidConfigurationException {
        Path file = context.dataFolder().resolve(name);
        YamlConfiguration yaml = new YamlConfiguration();
        if (Files.exists(file)) {
            yaml.load(file.toFile());
        }
        return yaml;
    }

    @Override
    public boolean isMatchRunning() {
        return match != null;
    }

    // ------------------------------------------------------------------ 이벤트

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Match.cleanLeftovers(event.getPlayer(), context.plugin());
        pack.send(event.getPlayer());
        String welcome = messages.getString("welcome", "");
        if (!welcome.isBlank()) {
            event.getPlayer().sendMessage(Component.text(welcome, NamedTextColor.GOLD));
        }
        Player joined = event.getPlayer();
        if (lobby.config().sendOnJoin() && lobby.built()) {
            context.runLater(() -> {
                if (joined.isOnline() && (match == null || !match.involves(joined.getUniqueId()))) {
                    lobby.enter(joined);
                }
            }, 10);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        queue.remove(event.getPlayer().getUniqueId());
        if (match != null) {
            match.onQuit(event.getPlayer());
        }
        if (match == null || !match.involves(event.getPlayer().getUniqueId())) {
            lobby.quit(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player hurt && lobby.inside(hurt.getUniqueId())
                && (match == null || !match.involves(hurt.getUniqueId()))) {
            event.setCancelled(true);
            return;
        }
        if (match != null) {
            match.onDamage(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        // 로비의 준비물(책): 퍼크 고르기
        if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND
                && (event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_AIR
                || event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK)
                && lobby.inside(event.getPlayer().getUniqueId()) && PerkMenu.isBook(event.getItem())
                && (match == null || !match.involves(event.getPlayer().getUniqueId()))) {
            event.setCancelled(true);
            event.getPlayer().openInventory(new PerkMenu(event.getPlayer()).getInventory());
            return;
        }
        if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND
                && event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                && lobby.onClick(event.getPlayer(), event.getClickedBlock())) {
            event.setCancelled(true);
            return;
        }
        if (match != null) {
            match.onInteractBlock(event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (match != null) {
            match.onInteractEntity(event);
        }
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (match != null && event.isSneaking()) {
            match.onSneak(event.getPlayer());
        }
    }

    // 경기 중에는 손 아이템을 바꾸거나 버릴 수 없다.
    @EventHandler
    public void onHeld(PlayerItemHeldEvent event) {
        if (match != null && match.involves(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            // F: 생존자 아이템 사용 (손전등 켜기/끄기, 열쇠로 해치 열기)
            match.useItem(event.getPlayer());
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if ((match != null && match.involves(event.getPlayer().getUniqueId())) || lobby.inside(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (match != null && match.involves(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof PerkMenu menu) {
            event.setCancelled(true);
            if (event.getRawSlot() >= 0 && event.getRawSlot() < event.getInventory().getSize()) {
                menu.click(event.getRawSlot());
            }
            return;
        }
        UUID id = event.getWhoClicked().getUniqueId();
        if ((match != null && match.involves(id)) || lobby.inside(id)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof PerkMenu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInput(PlayerInputEvent event) {
        if (match != null) {
            match.onJump(event.getPlayer(), event.getInput().isJump());
        }
    }

    @EventHandler
    public void onStopSpectating(PlayerStopSpectatingEntityEvent event) {
        if (match != null && match.onStopSpectating(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDismount(EntityDismountEvent event) {
        if (event.getEntity() instanceof Player rider) {
            lobby.onDismount(rider, event.getDismounted());
        }
        if (match != null) {
            match.onDismount(event);
        }
    }

    /** 맵 월드에는 저절로 몹이 생기지 않게 (연습 살인마 봇을 위해 난이도를 올릴 때). */
    @EventHandler
    public void onSpawn(org.bukkit.event.entity.CreatureSpawnEvent event) {
        org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason = event.getSpawnReason();
        boolean natural = reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL
                || reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CHUNK_GEN
                || reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.REINFORCEMENTS
                || reason == org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.PATROL;
        if (natural && event.getLocation().getWorld().getName().equals(MapWorld.WORLD)) {
            event.setCancelled(true);
        }
    }

    /** 팔 휘두르기 (좌클릭). 살인마의 기본 공격 런지. */
    @EventHandler
    public void onSwing(org.bukkit.event.player.PlayerAnimationEvent event) {
        if (match != null && event.getAnimationType() == org.bukkit.event.player.PlayerAnimationType.ARM_SWING) {
            match.onSwing(event.getPlayer());
        }
    }

    @EventHandler
    public void onFood(FoodLevelChangeEvent event) {
        if (lobby.inside(event.getEntity().getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (match != null && match.involves(event.getEntity().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ 명령어

    @Override
    public boolean command(CommandSender sender, String[] args) throws Exception {
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "join" -> join(sender);
            case "leave" -> leave(sender);
            case "hello" -> say(sender, messages.getString("hello", "안녕하세요"), NamedTextColor.GOLD);
            case "hud" -> hud(sender, args);
            case "lobby" -> lobbyCommand(sender, args);
            case "music" -> music(sender, args);
            case "pack" -> {
                say(sender, "리소스팩: " + pack.status(), NamedTextColor.WHITE);
                if (sender instanceof Player player) {
                    pack.send(player);
                }
            }
            case "testbot" -> testBot(sender);
            case "testbots" -> {
                // 진단 (콘솔): 살인마 없이 생존자 봇 2명으로 시작해 3초 뒤 상태를 적고 끝낸다
                if (!sender.hasPermission(ADMIN) || match != null) {
                    return true;
                }
                // testbot 이 2초 뒤 청크 티켓을 지우므로 그 뒤에 시작한다
                context.runLater(() -> {
                    start(sender, new String[] {"start", "rustyard", "bots", "2"});
                    Match running = match;
                    if (running != null) {
                        context.runLater(running::logBots, 60L);
                        context.runLater(() -> {
                            running.logBots();
                            if (match == running) {
                                running.stop("봇 테스트 끝");
                            }
                        }, 400L);
                    }
                }, 80L);
            }
            case "testerror", "arena", "start", "stop", "check" -> {
                if (!sender.hasPermission(ADMIN)) {
                    say(sender, "OP 만 사용할 수 있습니다.", NamedTextColor.RED);
                    return true;
                }
                switch (sub) {
                    case "testerror" -> testError(sender, args);
                    case "arena" -> arena(sender, args);
                    case "start" -> start(sender, args);
                    case "stop" -> stop(sender);
                    default -> check(sender, args);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** /bd hud 숫자: HUD 를 화면 가운데에서 왼쪽으로 얼마나 떨어뜨릴지 (GUI 픽셀). */
    private void hud(CommandSender sender, String[] args) throws IOException {
        if (!(sender instanceof Player player)) {
            say(sender, "게임 안에서만 쓸 수 있습니다.", NamedTextColor.RED);
            return;
        }
        int current = hudLeft.getOrDefault(player.getUniqueId(), Hud.DEFAULT_LEFT);
        if (args.length < 2) {
            say(sender, "지금 " + current + ". 화면 왼쪽 끝에 붙이려면 숫자를 키우고, 잘리면 줄이세요.",
                    NamedTextColor.WHITE);
            say(sender, "예: /bd hud 300 (GUI 배율 2, 1920 화면이면 약 440 이 왼쪽 끝) / 기본값 /bd hud "
                    + Hud.DEFAULT_LEFT, NamedTextColor.GRAY);
            return;
        }
        int value;
        try {
            value = Math.max(0, Math.min(1000, Integer.parseInt(args[1])));
        } catch (NumberFormatException e) {
            say(sender, "숫자를 입력하세요. 예: /bd hud 300", NamedTextColor.RED);
            return;
        }
        hudLeft.put(player.getUniqueId(), value);
        YamlConfiguration yaml = new YamlConfiguration();
        hudLeft.forEach((id, left) -> yaml.set(id.toString(), left));
        yaml.save(context.dataFolder().resolve("hud.yml").toFile());
        say(sender, "HUD 위치: " + value + " (경기 중이면 바로 바뀝니다)", NamedTextColor.GREEN);
    }

    private void join(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            say(sender, "게임 안에서만 쓸 수 있습니다.", NamedTextColor.RED);
            return;
        }
        if (lobby.built()) {
            lobby.enter(player);
            return;
        }
        if (match != null) {
            say(sender, "경기가 진행 중입니다. 끝난 뒤에 참가하세요.", NamedTextColor.RED);
            return;
        }
        queue.add(player.getUniqueId());
        announce(player.getName() + " 님이 참가했습니다 (" + queueSize() + "명)");
    }

    private void leave(CommandSender sender) {
        if (sender instanceof Player player && lobby.inside(player.getUniqueId())) {
            if (match != null && match.involves(player.getUniqueId())) {
                say(sender, "경기 중에는 나갈 수 없습니다.", NamedTextColor.RED);
                return;
            }
            lobby.leave(player);
            return;
        }
        if (sender instanceof Player player && queue.remove(player.getUniqueId())) {
            announce(player.getName() + " 님이 참가를 취소했습니다 (" + queueSize() + "명)");
        } else {
            say(sender, "참가 중이 아닙니다.", NamedTextColor.GRAY);
        }
    }

    private void start(CommandSender sender, String[] args) {
        if (match != null) {
            say(sender, "이미 경기 중입니다. /bd stop 으로 끝낼 수 있습니다.", NamedTextColor.RED);
            return;
        }
        if (args.length < 2) {
            say(sender, "사용법: /bd start 맵이름 [살인마닉네임|test|bot|killer|bots 봇수]", NamedTextColor.GRAY);
            return;
        }
        Arena arena = arenas.get(args[1]);
        if (arena == null) {
            say(sender, "그런 맵이 없습니다. /bd arena list", NamedTextColor.RED);
            return;
        }
        List<String> problems = arena.problems();
        if (!problems.isEmpty()) {
            say(sender, "맵 준비가 덜 됐습니다:", NamedTextColor.RED);
            problems.forEach(p -> say(sender, "- " + p, NamedTextColor.GRAY));
            return;
        }
        if (queue.isEmpty() && sender instanceof Player player) {
            queue.add(player.getUniqueId());
        }
        List<Player> players = new ArrayList<>();
        for (UUID id : queue) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                players.add(p);
            }
        }
        String option = args.length > 2 ? args[2] : null;
        if ("bots".equalsIgnoreCase(option)) {
            // 혼자 살인마: 내가 살인마, 생존자는 봇 (기본 3명, 최대 4명)
            int count = 3;
            if (args.length > 3) {
                try {
                    count = Math.max(1, Math.min(4, Integer.parseInt(args[3])));
                } catch (NumberFormatException ignored) {
                    // 기본값
                }
            }
            Player killer = sender instanceof Player player ? player : null;
            Match created = new Match(context, settings, arena, List.of(), killer, this::ended, hudLeft, count);
            match = created;
            queue.clear();
            try {
                created.begin();
            } catch (RuntimeException error) {
                created.stop("시작 중 오류");
                throw error;
            }
            say(sender, "생존자 봇 " + count + "명과 경기를 시작합니다. /bd stop 으로 끝냅니다.", NamedTextColor.GRAY);
            return;
        }
        boolean withBot = "bot".equalsIgnoreCase(option);
        boolean test = withBot || "test".equalsIgnoreCase(option);
        boolean killerPractice = "killer".equalsIgnoreCase(option);
        Player killer = null;
        if (killerPractice) {
            if (!(sender instanceof Player player)) {
                say(sender, "게임 안에서만 쓸 수 있습니다.", NamedTextColor.RED);
                return;
            }
            Match created = new Match(context, settings, arena, List.of(), player, this::ended, hudLeft);
            match = created;
            queue.clear();
            try {
                created.begin();
                created.practice();
            } catch (RuntimeException error) {
                created.stop("시작 중 오류");
                throw error;
            }
            return;
        }
        if (!test) {
            if (option != null) {
                killer = Bukkit.getPlayerExact(option);
                if (killer == null) {
                    say(sender, option + " 님이 접속해 있지 않습니다.", NamedTextColor.RED);
                    return;
                }
                if (!players.contains(killer)) {
                    players.add(killer);
                }
            } else if (players.size() >= 2) {
                killer = players.get(ThreadLocalRandom.current().nextInt(players.size()));
            } else {
                say(sender, "2명 이상이 /bd join 해야 합니다. 혼자 시험하려면 /bd start "
                        + arena.name + " test", NamedTextColor.RED);
                return;
            }
        }
        List<Player> survivorPlayers = new ArrayList<>(players);
        survivorPlayers.remove(killer);
        if (survivorPlayers.isEmpty()) {
            say(sender, "생존자가 없습니다.", NamedTextColor.RED);
            return;
        }
        int need = Match.requiredFor(settings, survivorPlayers.size());
        if (arena.count(Arena.Kind.GENERATOR) < need) {
            say(sender, "생존자 " + survivorPlayers.size() + "명이면 발전기가 " + need
                    + "곳 이상 필요합니다 (지금 " + arena.count(Arena.Kind.GENERATOR) + "곳)", NamedTextColor.RED);
            return;
        }
        Match created = new Match(context, settings, arena, survivorPlayers, killer, this::ended, hudLeft);
        match = created;
        queue.clear();
        try {
            created.begin();
            if (withBot) {
                created.enableBot();
            }
        } catch (RuntimeException error) {
            created.stop("시작 중 오류");
            throw error;
        }
    }

    /** 경기가 끝났을 때 (Match 가 부른다). */
    private void ended() {
        Match finished = match;
        match = null;
        if (finished != null && lobby != null) {
            lobby.finished(finished.results);
        }
    }

    /** 로비에서 자동 시작. 실패하면 이유. */
    private String startMatch(String map, Player killer, List<Player> survivorPlayers) {
        if (match != null) {
            return "이미 경기 중입니다";
        }
        Arena arena = arenas.get(map);
        if (arena == null) {
            return "맵 " + map + " 이 없습니다. OP 가 /bd arena build rustyard 로 지어야 합니다";
        }
        List<String> problems = arena.problems();
        if (!problems.isEmpty()) {
            return "맵 준비가 덜 됐습니다: " + String.join(", ", problems);
        }
        int need = Match.requiredFor(settings, survivorPlayers.size());
        if (arena.count(Arena.Kind.GENERATOR) < need) {
            return "발전기 자리가 모자랍니다";
        }
        Match created = new Match(context, settings, arena, survivorPlayers, killer, this::ended, hudLeft);
        match = created;
        queue.clear();
        try {
            created.begin();
        } catch (RuntimeException error) {
            created.stop("시작 중 오류");
            throw error;
        }
        return null;
    }

    /** 시험 서버용: 봇이 왜 사라지는지 몇 가지 방법으로 만들어 보고 결과를 남긴다. */
    private void testBot(CommandSender sender) {
        if (!sender.hasPermission(ADMIN)) {
            return;
        }
        org.bukkit.World world = Bukkit.getWorld(MapWorld.WORLD);
        Arena arena = arenas.get("rustyard");
        if (world == null || arena == null || arena.location(Arena.Kind.KILLER) == null) {
            say(sender, "봇 시험: 맵이 없습니다", NamedTextColor.RED);
            return;
        }
        Location at = arena.location(Arena.Kind.KILLER);
        org.bukkit.Difficulty before = world.getDifficulty();
        List<String> lines = new ArrayList<>();
        // 사람이 없는 시험 서버에서도 엔티티가 움직이도록 청크를 살려 둔다
        world.addPluginChunkTicket(at.getBlockX() >> 4, at.getBlockZ() >> 4, context.plugin());
        org.bukkit.World mainWorld = Bukkit.getWorlds().getFirst();
        Location mainSpawn = mainWorld.getSpawnLocation();
        mainWorld.addPluginChunkTicket(mainSpawn.getBlockX() >> 4, mainSpawn.getBlockZ() >> 4, context.plugin());
        java.util.function.BiConsumer<String, org.bukkit.entity.Entity> watch = (name, e) -> {
            lines.add(name + " 바로 valid=" + e.isValid());
            context.runLater(() -> {
                context.plugin().getLogger().info("봇 시험 " + name + ": 2초 뒤 valid=" + e.isValid() + " dead=" + e.isDead()
                        + " 난이도=" + e.getWorld().getDifficulty());
                e.remove();
            }, 40);
        };
        // A: 평화로움 그대로, 평화로움에서도 안 사라지게 (Paper 기능, 있으면)
        org.bukkit.entity.Husk a = Match.spawnBot(world, at, settings.killerScale());
        lines.add("A peaceful-override=" + Match.keepInPeaceful(a));
        watch.accept("A(평화로움+유지)", a);
        // B: 쉬움으로 바꾸고
        world.setDifficulty(org.bukkit.Difficulty.EASY);
        watch.accept("B(쉬움)", Match.spawnBot(world, at.clone().add(2, 0, 0), settings.killerScale()));
        // C: 기본 월드
        org.bukkit.World main = Bukkit.getWorlds().getFirst();
        watch.accept("C(기본월드 " + main.getDifficulty() + ")",
                Match.spawnBot(main, main.getSpawnLocation(), settings.killerScale()));
        // D: 일반 좀비 (꾸미지 않은)
        watch.accept("D(맨 좀비)", world.spawn(at.clone().add(-2, 0, 0), org.bukkit.entity.Zombie.class));
        lines.forEach(l -> context.plugin().getLogger().info("봇 시험 " + l));
        context.runLater(() -> {
            world.setDifficulty(before);
            world.removePluginChunkTickets(context.plugin());
            mainWorld.removePluginChunkTickets(context.plugin());
        }, 60);
    }

    /** /bd music 곡: 혼자서도 곡을 들어 볼 수 있게. */
    private void music(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            say(sender, "게임 안에서만 쓸 수 있습니다.", NamedTextColor.RED);
            return;
        }
        String which = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        String track = switch (which) {
            case "far", "1" -> "music.tr1";
            case "mid", "2" -> "music.tr2";
            case "near", "3" -> "music.tr3";
            case "chase" -> "music.chase";
            case "lobby" -> "music.lobby";
            case "ambient" -> "music.ambient";
            case "endgame" -> "music.endgame";
            default -> null;
        };
        if (which.equals("start")) {
            Music.sting(player, "music.chase_start", 1f);
            say(sender, "추격 시작음", NamedTextColor.GRAY);
            return;
        }
        if (which.equals("stop")) {
            Music.endPreview(player);
            say(sender, "미리듣기를 멈췄습니다.", NamedTextColor.GRAY);
            return;
        }
        if (track == null) {
            say(sender, "/bd music far|mid|near|chase|start|lobby|ambient|endgame|stop", NamedTextColor.GRAY);
            say(sender, "far, mid, near = 공포 반경 (살인마가 32, 22, 12칸 안), chase = 추격, start = 추격 시작음",
                    NamedTextColor.GRAY);
            return;
        }
        Music.preview(player, track);
        say(sender, "반복해서 들려 드립니다. 멈추기: /bd music stop", NamedTextColor.GREEN);
    }

    /** /bd lobby [build|auto on|off] */
    private void lobbyCommand(CommandSender sender, String[] args) throws IOException {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (action.equals("build") || action.equals("auto")) {
            if (!sender.hasPermission(ADMIN)) {
                say(sender, "OP 만 사용할 수 있습니다.", NamedTextColor.RED);
                return;
            }
            if (action.equals("auto")) {
                boolean on = args.length > 2 && args[2].equalsIgnoreCase("on");
                lobby.setAuto(on);
                say(sender, "로비 자동 시작: " + (on ? "켬" : "끔") + " (서버를 다시 켜면 game.yml 값으로 돌아갑니다)",
                        NamedTextColor.GREEN);
                return;
            }
            if (Bukkit.getWorld(MapWorld.WORLD) == null && MapWorld.open(context) == null) {
                say(sender, "맵 월드를 열지 못했습니다.", NamedTextColor.RED);
                return;
            }
            say(sender, "모닥불 로비를 짓는 중...", NamedTextColor.YELLOW);
            lobby.build();
            context.event("로비 생성");
            say(sender, "다 지었습니다. /bd lobby 로 가 보세요. 이제 접속하면 바로 로비로 갑니다.", NamedTextColor.GREEN);
            return;
        }
        if (!(sender instanceof Player player)) {
            say(sender, "사용법: /bd lobby build | auto on|off", NamedTextColor.GRAY);
            return;
        }
        if (match != null && match.involves(player.getUniqueId())) {
            say(sender, "경기 중입니다.", NamedTextColor.RED);
            return;
        }
        lobby.enter(player);
    }

    private void stop(CommandSender sender) {
        if (match == null) {
            say(sender, "진행 중인 경기가 없습니다.", NamedTextColor.GRAY);
            return;
        }
        match.stop("관리자가 중단했습니다");
    }

    private void check(CommandSender sender, String[] args) {
        Arena arena = arenas.get(args.length > 1 ? args[1] : editing.get(sender.getName()));
        if (arena == null) {
            say(sender, "사용법: /bd check 맵이름", NamedTextColor.GRAY);
            return;
        }
        info(sender, arena);
        List<String> problems = arena.problems();
        if (problems.isEmpty()) {
            say(sender, "준비 완료. 생존자 4명이면 발전기 " + Match.requiredFor(settings, 4)
                    + "곳 이상이 필요합니다.", NamedTextColor.GREEN);
        } else {
            problems.forEach(p -> say(sender, "- " + p, NamedTextColor.RED));
        }
    }

    // ------------------------------------------------------------------ 맵 설치

    private void arena(CommandSender sender, String[] args) throws IOException {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "help";
        switch (action) {
            case "create" -> {
                if (!(sender instanceof Player player) || args.length < 3) {
                    say(sender, "게임 안에서: /bd arena create 맵이름", NamedTextColor.GRAY);
                    return;
                }
                String name = args[2].toLowerCase(Locale.ROOT);
                if (!Arena.validName(name)) {
                    say(sender, "맵 이름은 영어 소문자, 숫자, _ 와 - 만 씁니다.", NamedTextColor.RED);
                    return;
                }
                if (arenas.get(name) != null) {
                    say(sender, "이미 있는 이름입니다. /bd arena select " + name, NamedTextColor.RED);
                    return;
                }
                arenas.save(new Arena(name, player.getWorld().getName()));
                editing.put(sender.getName(), name);
                say(sender, "맵 " + name + " 을 만들었습니다. 이제 /bd arena add 로 위치를 등록하세요.",
                        NamedTextColor.GREEN);
                arenaHelp(sender);
            }
            case "select" -> {
                Arena arena = arenas.get(args.length > 2 ? args[2] : null);
                if (arena == null) {
                    say(sender, "그런 맵이 없습니다.", NamedTextColor.RED);
                    return;
                }
                editing.put(sender.getName(), arena.name);
                say(sender, "편집할 맵: " + arena.name, NamedTextColor.GREEN);
            }
            case "add" -> add(sender, args);
            case "remove" -> remove(sender);
            case "info" -> {
                Arena arena = arenas.get(args.length > 2 ? args[2] : editing.get(sender.getName()));
                if (arena == null) {
                    say(sender, "사용법: /bd arena info 맵이름", NamedTextColor.GRAY);
                } else {
                    info(sender, arena);
                }
            }
            case "show" -> show(sender);
            case "demo" -> demo(sender, args);
            case "build" -> build(sender, args);
            case "tp" -> teleport(sender, args);
            case "list" -> say(sender, "맵: " + (arenas.names().isEmpty() ? "없음"
                    : String.join(", ", arenas.names())), NamedTextColor.WHITE);
            default -> arenaHelp(sender);
        }
    }

    private void demo(CommandSender sender, String[] args) throws IOException {
        if (!(sender instanceof Player player)) {
            say(sender, "게임 안에서만 쓸 수 있습니다.", NamedTextColor.RED);
            return;
        }
        String name = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "demo";
        if (!Arena.validName(name)) {
            say(sender, "맵 이름은 영어 소문자, 숫자, _ 와 - 만 씁니다.", NamedTextColor.RED);
            return;
        }
        if (arenas.get(name) != null) {
            say(sender, "이미 있는 이름입니다. 다른 이름을 쓰세요: /bd arena demo 새이름", NamedTextColor.RED);
            return;
        }
        if (match != null) {
            say(sender, "경기 중에는 지을 수 없습니다.", NamedTextColor.RED);
            return;
        }
        if (args.length < 4 || !args[3].equalsIgnoreCase("confirm")) {
            int size = DemoMap.RADIUS * 2 + 1;
            say(sender, "지금 서 있는 자리를 가운데로 " + size + "x" + size + "칸, 높이 " + DemoMap.HEIGHT
                    + "칸을 지우고 시험용 맵을 짓습니다. 되돌릴 수 없으니 빈 평지에서 하세요.", NamedTextColor.YELLOW);
            player.sendMessage(Component.text("[BD] ", NamedTextColor.DARK_RED)
                    .append(Component.text("[여기에 짓기]", NamedTextColor.AQUA)
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand(
                                    "/bd arena demo " + name + " confirm"))));
            return;
        }
        Arena arena = DemoMap.build(player.getLocation(), name);
        arenas.save(arena);
        editing.put(sender.getName(), name);
        context.event("시험용 맵 생성: " + name);
        info(sender, arena);
        say(sender, "다 지었습니다. 혼자 시험: /bd start " + name + " test", NamedTextColor.GREEN);
    }

    /** /bd arena build rustyard [confirm]: 맵 전용 월드에 녹슨 정비소를 짓고 등록한다. 콘솔에서도 된다. */
    private void build(CommandSender sender, String[] args) throws IOException {
        String design = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        if (!design.equals("rustyard")) {
            say(sender, "사용법: /bd arena build rustyard  (녹슨 정비소, 144x128칸)", NamedTextColor.GRAY);
            return;
        }
        if (match != null) {
            say(sender, "경기 중에는 지을 수 없습니다.", NamedTextColor.RED);
            return;
        }
        org.bukkit.World world = Bukkit.getWorld(MapWorld.WORLD);
        if (world == null) {
            world = MapWorld.open(context);
        }
        if (world == null) {
            say(sender, "맵 월드를 열지 못했습니다. /bd errors 를 확인하세요.", NamedTextColor.RED);
            return;
        }
        boolean confirmed = args.length > 3 && args[3].equalsIgnoreCase("confirm");
        if (!confirmed && arenas.get(design) != null) {
            say(sender, "이미 지은 맵이 있습니다. 다시 지으면 구역 배치가 새로 섞입니다.", NamedTextColor.YELLOW);
            Component button = Component.text("[BD] ", NamedTextColor.DARK_RED)
                    .append(Component.text("[다시 짓기]", NamedTextColor.AQUA)
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand(
                                    "/bd arena build " + design + " confirm")));
            sender.sendMessage(button);
            return;
        }
        say(sender, "녹슨 정비소를 짓는 중입니다. 서버가 몇 초 멈출 수 있습니다...", NamedTextColor.YELLOW);
        long started = System.currentTimeMillis();
        long seed = args.length > 4 ? Long.parseLong(args[4]) : ThreadLocalRandom.current().nextLong();
        Rustyard map = new Rustyard(world, seed);
        Arena arena = map.build(design);
        arenas.save(arena);
        editing.put(sender.getName(), design);
        try {
            MapPreview.write(world, map.points, context.dataFolder().resolve("maps"));
        } catch (Exception error) {
            context.report("맵 미리보기 그림", error);
        }
        long seconds = (System.currentTimeMillis() - started) / 1000;
        context.plugin().getLogger().info("맵 생성 완료: " + design + " " + seconds + "초, " + String.join(", ", map.notes));
        context.event("맵 생성: " + design + " (씨앗 " + seed + ", " + seconds + "초) " + String.join(", ", map.notes));
        say(sender, "다 지었습니다 (" + seconds + "초). " + String.join(", ", map.notes), NamedTextColor.GREEN);
        info(sender, arena);
        if (!fogReady) {
            say(sender, fogNote != null ? fogNote : "안개 데이터팩이 아직 없습니다.", NamedTextColor.GOLD);
        }
        if (sender instanceof Player player) {
            player.sendMessage(Component.text("[BD] ", NamedTextColor.DARK_RED)
                    .append(Component.text("[맵으로 가기]", NamedTextColor.AQUA)
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/bd arena tp " + design))));
        }
        say(sender, "경기: /bd start " + design + "  ·  혼자 시험: /bd start " + design + " test", NamedTextColor.GRAY);
    }

    private void teleport(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            say(sender, "게임 안에서만 쓸 수 있습니다.", NamedTextColor.RED);
            return;
        }
        Arena arena = arenas.get(args.length > 2 ? args[2] : editing.get(sender.getName()));
        if (arena == null || arena.world() == null) {
            say(sender, "사용법: /bd arena tp 맵이름", NamedTextColor.GRAY);
            return;
        }
        Location at = arena.location(Arena.Kind.KILLER);
        if (at == null) {
            at = arena.location(Arena.Kind.SURVIVOR);
        }
        if (at == null) {
            say(sender, "이 맵에는 갈 위치가 없습니다.", NamedTextColor.RED);
            return;
        }
        player.teleport(at);
    }

    private void arenaHelp(CommandSender sender) {
        say(sender, "/bd arena build rustyard : 맵 전용 월드에 녹슨 정비소(144x128)를 짓고 자동 등록", NamedTextColor.GRAY);
        say(sender, "/bd arena tp 맵이름 : 그 맵으로 이동", NamedTextColor.GRAY);
        say(sender, "/bd arena demo : 이 자리에 시험용 맵을 자동으로 짓고 등록", NamedTextColor.GRAY);
        say(sender, "/bd arena add gen|hook|gate|window|locker : 바라보는 블록을 발전기, 갈고리, 탈출구 레버, "
                + "창틀 아래 블록, 로커(아래 칸)로 등록", NamedTextColor.GRAY);
        say(sender, "/bd arena add pallet : 판자가 떨어질 1칸 통로에 서서 등록", NamedTextColor.GRAY);
        say(sender, "/bd arena add killer|survivor|lobby : 서 있는 자리를 시작 위치나 끝난 뒤 위치로 등록",
                NamedTextColor.GRAY);
        say(sender, "/bd arena remove : 가장 가까운 등록 위치 지우기 / show : 30초간 표시 / info : 개수",
                NamedTextColor.GRAY);
    }

    private void add(CommandSender sender, String[] args) throws IOException {
        Arena arena = editingArena(sender);
        if (arena == null || !(sender instanceof Player player)) {
            return;
        }
        Arena.Kind kind = Arena.Kind.of(args.length > 2 ? args[2] : "");
        if (kind == null) {
            say(sender, "종류: gen, hook, gate, pallet, window, locker, killer, survivor, lobby",
                    NamedTextColor.RED);
            return;
        }
        Location at;
        if (kind.look) {
            Block block = player.getTargetBlockExact(6);
            if (block == null) {
                say(sender, "6칸 안의 블록을 바라보고 입력하세요.", NamedTextColor.RED);
                return;
            }
            at = block.getLocation();
        } else {
            at = player.getLocation();
        }
        String failure = arena.add(kind, at);
        if (failure != null) {
            say(sender, failure, NamedTextColor.RED);
            return;
        }
        arenas.save(arena);
        say(sender, kind.label + " 등록 (" + arena.count(kind) + "개)", NamedTextColor.GREEN);
    }

    private void remove(CommandSender sender) throws IOException {
        Arena arena = editingArena(sender);
        if (arena == null || !(sender instanceof Player player)) {
            return;
        }
        Block target = player.getTargetBlockExact(6);
        Location at = target != null ? target.getLocation().add(0.5, 0.5, 0.5) : player.getLocation();
        String removed = arena.removeNearest(at, 3);
        if (removed == null && target != null) {
            removed = arena.removeNearest(player.getLocation(), 3);
        }
        if (removed == null) {
            say(sender, "3칸 안에 등록된 위치가 없습니다.", NamedTextColor.RED);
            return;
        }
        arenas.save(arena);
        say(sender, removed + " 하나를 지웠습니다.", NamedTextColor.YELLOW);
    }

    private void show(CommandSender sender) {
        Arena arena = editingArena(sender);
        if (arena == null || arena.world() == null) {
            return;
        }
        int shown = 0;
        for (Arena.Kind kind : Arena.Kind.values()) {
            List<Location> list = arena.locations(kind);
            for (int i = 0; i < list.size(); i++) {
                Location at = kind.block ? list.get(i).clone().add(0.5, kind.look ? 1.6 : 0.6, 0.5)
                        : list.get(i).clone().add(0, 2.2, 0);
                String name = kind.label + " " + (i + 1);
                TextDisplay display = context.track(arena.world().spawn(at, TextDisplay.class, d -> {
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setSeeThrough(true);
                    d.text(Component.text(name, NamedTextColor.AQUA));
                }));
                context.runLater(display::remove, 600L);
                shown++;
            }
        }
        say(sender, shown + "곳을 30초 동안 표시합니다.", NamedTextColor.GREEN);
    }

    private void info(CommandSender sender, Arena arena) {
        StringBuilder line = new StringBuilder("맵 " + arena.name + " (" + arena.worldName + "): ");
        for (Arena.Kind kind : Arena.Kind.values()) {
            line.append(kind.label).append(' ').append(arena.count(kind)).append("  ");
        }
        say(sender, line.toString().trim(), NamedTextColor.WHITE);
    }

    private Arena editingArena(CommandSender sender) {
        Arena arena = arenas.get(editing.get(sender.getName()));
        if (arena == null) {
            say(sender, "먼저 /bd arena create 이름 또는 /bd arena select 이름", NamedTextColor.RED);
        }
        return arena;
    }

    private void testError(CommandSender sender, String[] args) {
        context.event("시험용 오류를 냅니다");
        if (args.length > 1 && args[1].equalsIgnoreCase("task")) {
            context.runLater(() -> {
                throw new IllegalStateException("시험용 오류 (예약 작업)");
            }, 20L);
            say(sender, "1초 뒤 오류가 납니다.", NamedTextColor.GRAY);
            return;
        }
        throw new IllegalStateException("시험용 오류 (명령어)");
    }

    // ------------------------------------------------------------------ 자동완성과 도우미

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        boolean admin = sender.hasPermission(ADMIN);
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(List.of("join", "leave", "lobby", "music", "hello", "pack", "hud"));
            if (admin) {
                options.addAll(List.of("arena", "start", "stop", "check", "testerror"));
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("music")) {
            options.addAll(List.of("far", "mid", "near", "chase", "start", "lobby", "ambient", "endgame", "stop"));
        } else if (admin) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (args.length == 2 && sub.equals("lobby")) {
                options.addAll(List.of("build", "auto"));
            } else if (args.length == 3 && sub.equals("lobby") && args[1].equalsIgnoreCase("auto")) {
                options.addAll(List.of("on", "off"));
            } else if (args.length == 2 && sub.equals("arena")) {
                options.addAll(List.of("build", "tp", "demo", "create", "select", "add", "remove", "info", "show", "list"));
            } else if (args.length == 2 && (sub.equals("start") || sub.equals("check"))) {
                options.addAll(arenas.names());
            } else if (args.length == 2 && sub.equals("testerror")) {
                options.add("task");
            } else if (args.length == 3 && sub.equals("arena")) {
                String action = args[1].toLowerCase(Locale.ROOT);
                if (action.equals("add")) {
                    Arrays.stream(Arena.Kind.values()).forEach(k -> options.add(k.id));
                } else if (action.equals("build")) {
                    options.add("rustyard");
                } else if (action.equals("select") || action.equals("info") || action.equals("tp")) {
                    options.addAll(arenas.names());
                }
            } else if (args.length == 3 && sub.equals("start")) {
                options.add("test");
                options.add("bot");
                options.add("killer");
                options.add("bots");
                Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            }
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    private long queueSize() {
        return queue.stream().filter(id -> Bukkit.getPlayer(id) != null).count();
    }

    private void announce(String text) {
        Component line = Component.text("[BD] ", NamedTextColor.DARK_RED)
                .append(Component.text(text, NamedTextColor.YELLOW));
        Bukkit.getOnlinePlayers().forEach(p -> p.sendMessage(line));
    }

    private static void say(CommandSender sender, String text, NamedTextColor color) {
        sender.sendMessage(Component.text("[BD] ", NamedTextColor.DARK_RED).append(Component.text(text, color)));
    }
}
