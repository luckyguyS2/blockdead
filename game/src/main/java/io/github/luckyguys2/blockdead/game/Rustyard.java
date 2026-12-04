package io.github.luckyguys2.blockdead.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Biome;

/**
 * 녹슨 정비소. 144x128칸(16칸 구역 9x8), 원작 평균 맵을 가로지르는 시간과 같게 맞춘 크기.
 * 본관, 오두막, 탈출구 2곳은 자리가 고정이고 나머지 구역은 지을 때마다 섞는다.
 *
 * 좌표: 맵 안쪽은 x 0..143, z 0..127. 땅은 y=FLOOR, 발 딛는 칸은 FLOOR+1.
 * 점프가 없으므로 사람이 다니는 곳에는 1칸 턱을 만들지 않는다 (계단과 반 블록만).
 */
final class Rustyard {

    static final int W = 144;
    static final int D = 128;
    static final int T = 16;
    static final int COLS = W / T;
    static final int ROWS = D / T;
    static final int FLOOR = 64;
    /** 담장 밖 숲의 폭. */
    static final int RING = 24;
    static final int TOP = 24;

    /** 생성 결과. 미리보기와 등록에 쓴다. */
    record Point(Arena.Kind kind, int x, int y, int z) {}

    enum Tile {
        MAIN, SHACK, GATE_W, GATE_E,
        GYM_T, GYM_L, JUNK, LOGS_PALLET, BRICK_WINDOW,
        ROCKS, TREES, CRATES, WRECK, FENCE, TANK, GRASS, LOGS, CONTAINERS;

        boolean loop() {
            return this == GYM_T || this == GYM_L || this == JUNK || this == LOGS_PALLET || this == BRICK_WINDOW;
        }
    }

    private final World world;
    private final Random random;
    final Tile[][] grid = new Tile[COLS][ROWS];
    final List<Point> points = new ArrayList<>();
    private final List<int[]> genCandidates = new ArrayList<>();
    private final List<int[]> hookCandidates = new ArrayList<>();
    private final List<int[]> levers = new ArrayList<>();
    final List<String> notes = new ArrayList<>();

    Rustyard(World world, long seed) {
        this.world = world;
        this.random = new Random(seed);
    }

    // ------------------------------------------------------------------ 전체 순서

    Arena build(String name) {
        clear();
        ground();
        forest();
        outerWall();
        layout();
        for (int c = 0; c < COLS; c++) {
            for (int r = 0; r < ROWS; r++) {
                if (grid[c][r] != null && grid[c][r] != Tile.MAIN) {
                    tile(c, r, grid[c][r]);
                }
            }
        }
        mainCompound();
        reach = reachable(70, 77);
        placeGenerators();
        placeHooks();
        spawns();
        paintBiome(world);

        Arena arena = new Arena(name, world.getName());
        for (Point p : points) {
            Location at = p.kind().block
                    ? new Location(world, p.x(), p.y(), p.z())
                    : new Location(world, p.x() + 0.5, p.y(), p.z() + 0.5, yawToCenter(p.x(), p.z()), 0);
            arena.add(p.kind(), at);
        }
        return arena;
    }

    private Blocks brush(int x, int z, int turn, boolean flip, int size) {
        return new Blocks(world, x, FLOOR, z, turn, flip, size, random);
    }

    private Blocks whole() {
        return brush(0, 0, 0, false, 1);
    }

    private void point(Arena.Kind kind, Blocks b, int x, int y, int z) {
        points.add(new Point(kind, b.wx(x, z), FLOOR + y, b.wz(x, z)));
    }

    private static float yawToCenter(int x, int z) {
        double dx = W / 2.0 - x;
        double dz = D / 2.0 - z;
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    // ------------------------------------------------------------------ 땅, 숲, 담장

    private void clear() {
        for (int x = -RING; x < W + RING; x++) {
            for (int z = -RING; z < D + RING; z++) {
                for (int y = FLOOR - 3; y <= FLOOR + TOP; y++) {
                    var block = world.getBlockAt(x, y, z);
                    if (!block.getType().isAir()) {
                        block.setType(org.bukkit.Material.AIR, false);
                    }
                }
            }
        }
    }

    private void ground() {
        Blocks b = whole();
        for (int x = -RING; x < W + RING; x++) {
            for (int z = -RING; z < D + RING; z++) {
                double n = noise(x, z);
                String top;
                boolean inside = x >= 0 && x < W && z >= 0 && z < D;
                if (!inside) {
                    top = n > 0.55 ? "podzol" : n > 0.35 ? "coarse_dirt" : "grass_block";
                } else if (n > 0.86) {
                    top = "gravel";
                } else if (n > 0.6) {
                    top = "coarse_dirt";
                } else if (n > 0.5) {
                    top = "podzol";
                } else if (n < 0.12) {
                    top = "mud";
                } else if (n < 0.2) {
                    top = "rooted_dirt";
                } else {
                    top = "grass_block";
                }
                b.set(x, 0, z, top);
                b.set(x, -1, z, "dirt");
                b.set(x, -2, z, "dirt");
                b.set(x, -3, z, "deepslate");
            }
        }
    }

    /** 0..1 사이의 부드러운 값. 땅 무늬용. */
    private static double noise(int x, int z) {
        double v = Math.sin(x * 0.21 + Math.cos(z * 0.13) * 2.0) * 0.5
                + Math.sin(z * 0.17 + Math.sin(x * 0.07) * 3.0) * 0.35
                + hash(x, z) * 0.3;
        return Math.max(0, Math.min(1, v * 0.5 + 0.5));
    }

    private static double hash(int x, int z) {
        long h = x * 73856093L ^ z * 19349663L;
        h = (h ^ (h >>> 13)) * 0x5bd1e995L;
        return ((h ^ (h >>> 15)) & 0xffff) / 65535.0 - 0.5;
    }

    /** 담장 밖을 둘러싼 숲. 안개 너머로 나무 실루엣만 보인다. */
    private void forest() {
        Blocks b = whole();
        for (int x = -RING + 2; x < W + RING - 2; x += 3) {
            for (int z = -RING + 2; z < D + RING - 2; z += 3) {
                boolean inside = x >= -3 && x < W + 3 && z >= -3 && z < D + 3;
                if (inside || inExitCorridor(x, z) || !b.chance(0.55)) {
                    continue;
                }
                int tx = x + b.between(-1, 1);
                int tz = z + b.between(-1, 1);
                if (b.chance(0.35)) {
                    deadTree(b, tx, tz, b.between(6, 10));
                } else {
                    pine(b, tx, tz, b.between(10, 17));
                }
            }
        }
    }

    private boolean inExitCorridor(int x, int z) {
        return (x < 0 && z >= 18 && z <= 29) || (x >= W && z >= 98 && z <= 109);
    }

    private void pine(Blocks b, int x, int z, int height) {
        for (int y = 1; y <= height; y++) {
            b.set(x, y, z, "spruce_log");
        }
        for (int y = 4; y <= height + 1; y++) {
            int radius = Math.max(0, (height + 1 - y) / 3);
            if ((y & 1) == 1 && radius > 0) {
                radius--;
            }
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
        b.set(x, height + 1, z, "spruce_leaves[persistent=true]");
    }

    private void deadTree(Blocks b, int x, int z, int height) {
        String log = b.pick("dark_oak_log", "spruce_log", "stripped_dark_oak_log");
        for (int y = 1; y <= height; y++) {
            b.set(x, y, z, log);
        }
        int branches = b.between(2, 4);
        for (int i = 0; i < branches; i++) {
            int y = b.between(height / 2, height);
            int dir = b.random.nextInt(4);
            int dx = dir == 0 ? 1 : dir == 1 ? -1 : 0;
            int dz = dir == 2 ? 1 : dir == 3 ? -1 : 0;
            int length = b.between(1, 3);
            String axis = dx != 0 ? "x" : "z";
            for (int s = 1; s <= length; s++) {
                b.set(x + dx * s, y + (s == length ? 1 : 0), z + dz * s,
                        log.replace("stripped_", "stripped_") + "[axis=" + (s == length ? "y" : axis) + "]");
            }
        }
    }

    /** 원작처럼 8칸마다 기둥이 있는 콘크리트 담. 탈출구 자리는 비운다. */
    private void outerWall() {
        Blocks b = whole();
        for (int i = -1; i <= Math.max(W, D); i++) {
            if (i <= W) {
                wallColumn(b, i, -1, i);
                wallColumn(b, i, D, i);
            }
            if (i <= D) {
                wallColumn(b, -1, i, i);
                wallColumn(b, W, i, i);
            }
        }
    }

    private void wallColumn(Blocks b, int x, int z, int along) {
        if ((x == -1 && z >= 22 && z <= 25) || (x == W && z >= 102 && z <= 105)) {
            return; // 탈출구 문 자리
        }
        boolean post = Math.floorMod(along, 8) == 0;
        int height = post ? 7 : 6;
        for (int y = 1; y <= height; y++) {
            String block;
            if (post) {
                block = y == height ? "polished_andesite" : "smooth_stone";
            } else if (y == height) {
                block = "andesite_wall";
            } else {
                block = b.pick("light_gray_concrete", "gray_concrete", "andesite", "cyan_terracotta", "light_gray_terracotta");
            }
            b.set(x, y, z, block);
        }
        if (!post && b.chance(0.12)) {
            b.set(x, 1, z, "mossy_cobblestone");
        }
    }

    // ------------------------------------------------------------------ 구역 배치

    private void layout() {
        for (int c = 3; c <= 5; c++) {
            for (int r = 3; r <= 4; r++) {
                grid[c][r] = Tile.MAIN;
            }
        }
        grid[7][1] = Tile.SHACK;
        grid[0][1] = Tile.GATE_W;
        grid[8][6] = Tile.GATE_E;

        List<Tile> loops = new ArrayList<>(List.of(
                Tile.GYM_T, Tile.GYM_T, Tile.GYM_T, Tile.GYM_L, Tile.GYM_L,
                Tile.JUNK, Tile.JUNK, Tile.JUNK, Tile.JUNK,
                Tile.LOGS_PALLET, Tile.LOGS_PALLET, Tile.BRICK_WINDOW, Tile.BRICK_WINDOW));
        List<int[]> free = new ArrayList<>();
        for (int c = 0; c < COLS; c++) {
            for (int r = 0; r < ROWS; r++) {
                if (grid[c][r] == null) {
                    free.add(new int[] {c, r});
                }
            }
        }
        Collections.shuffle(free, random);
        // 판자 구역끼리는 붙지 않게 (대각선 포함) 놓는다. 그래야 '무한 루프'가 안 생긴다.
        for (Tile loop : loops) {
            int[] spot = null;
            for (int[] cell : free) {
                if (grid[cell[0]][cell[1]] == null && !nearLoop(cell[0], cell[1])) {
                    spot = cell;
                    break;
                }
            }
            if (spot == null) {
                for (int[] cell : free) {
                    if (grid[cell[0]][cell[1]] == null) {
                        spot = cell;
                        break;
                    }
                }
            }
            if (spot != null) {
                grid[spot[0]][spot[1]] = loop;
            }
        }
        Tile[] fillers = {
            Tile.ROCKS, Tile.TREES, Tile.TREES, Tile.CRATES, Tile.WRECK, Tile.FENCE,
            Tile.TANK, Tile.GRASS, Tile.LOGS, Tile.CONTAINERS, Tile.TREES, Tile.ROCKS, Tile.WRECK
        };
        int i = random.nextInt(fillers.length);
        for (int[] cell : free) {
            if (grid[cell[0]][cell[1]] == null) {
                grid[cell[0]][cell[1]] = fillers[i++ % fillers.length];
            }
        }
    }

    private boolean nearLoop(int c, int r) {
        for (int dc = -1; dc <= 1; dc++) {
            for (int dr = -1; dr <= 1; dr++) {
                int nc = c + dc;
                int nr = r + dr;
                if (nc >= 0 && nc < COLS && nr >= 0 && nr < ROWS && grid[nc][nr] != null && grid[nc][nr].loop()) {
                    return true;
                }
            }
        }
        return false;
    }

    private void tile(int c, int r, Tile kind) {
        boolean fixed = kind == Tile.SHACK || kind == Tile.GATE_W || kind == Tile.GATE_E;
        int turn = fixed ? 0 : random.nextInt(4);
        boolean flip = !fixed && random.nextBoolean();
        Blocks b = brush(c * T, r * T, turn, flip, T);
        switch (kind) {
            case SHACK -> shack(b);
            case GATE_W -> gate(b, true);
            case GATE_E -> gate(b, false);
            case GYM_T -> gymT(b);
            case GYM_L -> gymL(b);
            case JUNK -> junk(b);
            case LOGS_PALLET -> logs(b, true);
            case LOGS -> logs(b, false);
            case BRICK_WINDOW -> brickWindow(b);
            case ROCKS -> rocks(b);
            case TREES -> trees(b);
            case CRATES -> crates(b);
            case WRECK -> wreck(b);
            case FENCE -> fence(b);
            case TANK -> tank(b);
            case GRASS -> grass(b);
            case CONTAINERS -> containers(b);
            default -> { }
        }
        if (!kind.loop() && !fixed) {
            clutter(b, b.between(2, 4));
        }
        scatter(b, kind == Tile.GRASS ? 0.35 : 0.12);
        findSpots(b, kind);
    }

    /** 구역 안에서 발전기와 갈고리를 놓을 만한 빈 자리를 찾는다. */
    private void findSpots(Blocks b, Tile kind) {
        List<int[]> gen = new ArrayList<>();
        List<int[]> hook = new ArrayList<>();
        for (int x = 3; x <= 12; x++) {
            for (int z = 3; z <= 12; z++) {
                if (open(b, x, z, 2)) {
                    gen.add(new int[] {b.wx(x, z), b.wz(x, z)});
                }
                if (open(b, x, z, 1)) {
                    hook.add(new int[] {b.wx(x, z), b.wz(x, z)});
                }
            }
        }
        if (!gen.isEmpty() && kind != Tile.GATE_W && kind != Tile.GATE_E) {
            genCandidates.add(gen.get(random.nextInt(gen.size())));
        }
        if (!hook.isEmpty()) {
            int[] pick = hook.get(random.nextInt(hook.size()));
            hookCandidates.add(pick);
        }
    }

    /** (x,z) 둘레 radius 칸이 발 높이 두 칸 모두 비어 있는지. */
    private boolean open(Blocks b, int x, int z, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (!b.air(x + dx, 1, z + dz) && !b.get(x + dx, 1, z + dz).endsWith("grass")
                        && !b.get(x + dx, 1, z + dz).equals("fern")) {
                    return false;
                }
                if (!b.air(x + dx, 2, z + dz) && !b.get(x + dx, 2, z + dz).equals("tall_grass")) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 시야를 가리는 작은 소품을 빈 곳에 몇 개 더 놓는다. */
    private void clutter(Blocks b, int count) {
        for (int i = 0; i < count; i++) {
            int x = b.between(1, 14);
            int z = b.between(1, 14);
            if (!open(b, x, z, 1)) {
                continue;
            }
            switch (b.random.nextInt(5)) {
                case 0 -> bush(b, x, z, 1);
                case 1 -> boulder(b, x, z, 1, 2);
                case 2 -> tires(b, x, z, b.between(1, 3));
                case 3 -> {
                    barrel(b, x, z);
                    barrel(b, x + 1, z);
                }
                default -> deadTree(b, x, z, b.between(4, 7));
            }
        }
    }

    /** 풀과 덤불을 흩뿌린다. 빈 땅 위에만. */
    private void scatter(Blocks b, double density) {
        for (int x = 0; x < T; x++) {
            for (int z = 0; z < T; z++) {
                if (!b.air(x, 1, z) || !b.chance(density)) {
                    continue;
                }
                String below = b.get(x, 0, z);
                if (!below.equals("grass_block") && !below.equals("podzol") && !below.equals("coarse_dirt")
                        && !below.equals("rooted_dirt")) {
                    continue;
                }
                double r = b.random.nextDouble();
                if (r < 0.5) {
                    b.set(x, 1, z, "short_grass");
                } else if (r < 0.65) {
                    b.set(x, 1, z, "fern");
                } else if (r < 0.8 && b.air(x, 2, z)) {
                    b.set(x, 1, z, "tall_grass[half=lower]");
                    b.set(x, 2, z, "tall_grass[half=upper]");
                } else if (r < 0.92) {
                    b.set(x, 1, z, "dead_bush");
                } else {
                    b.set(x, 1, z, "brown_mushroom");
                }
            }
        }
    }

    // ------------------------------------------------------------------ 소품

    private static final String[] RUST = {
        "brown_terracotta", "red_terracotta", "orange_terracotta", "light_gray_terracotta", "gray_terracotta",
        "cyan_terracotta", "white_terracotta"
    };

    /** 폐차. alongX 면 x 방향으로 6칸, 폭 3칸. y 는 바닥 높이. */
    private void car(Blocks b, int x, int y, int z, boolean alongX, boolean wrecked) {
        String body = RUST[b.random.nextInt(RUST.length)];
        for (int l = 0; l < 6; l++) {
            for (int w = 0; w < 3; w++) {
                int cx = alongX ? x + l : x + w;
                int cz = alongX ? z + w : z + l;
                boolean wheel = (l == 1 || l == 4) && (w == 0 || w == 2);
                b.set(cx, y, cz, wheel ? "black_terracotta" : body);
                boolean cabin = l >= 1 && l <= 4;
                if (cabin) {
                    boolean glass = (l == 2 || l == 3);
                    String top = glass ? (w == 1 ? body : "tinted_glass") : body;
                    if (!(wrecked && b.chance(0.25))) {
                        b.set(cx, y + 1, cz, top);
                    }
                } else if (b.air(cx, y + 1, cz) && !wrecked) {
                    String facing = alongX ? (l == 0 ? "west" : "east") : (l == 0 ? "north" : "south");
                    b.set(cx, y + 1, cz, "dark_oak_trapdoor[half=bottom,facing=" + facing + "]");
                }
            }
        }
    }

    private void tires(Blocks b, int x, int z, int height) {
        for (int y = 1; y <= height; y++) {
            b.set(x, y, z, "black_terracotta");
        }
        if (b.air(x, height + 1, z) && b.chance(0.5)) {
            b.set(x, height + 1, z, "black_carpet");
        }
    }

    private void barrel(Blocks b, int x, int z) {
        b.set(x, 1, z, b.pick("barrel[facing=up]", "composter", "cauldron"));
    }

    private void bush(Blocks b, int x, int z, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > radius + 1 || !b.chance(0.8)) {
                    continue;
                }
                int h = dx == 0 && dz == 0 ? 2 : 1;
                for (int y = 1; y <= h; y++) {
                    b.set(x + dx, y, z + dz, b.pick("dark_oak_leaves[persistent=true]", "spruce_leaves[persistent=true]",
                            "azalea_leaves[persistent=true]"));
                }
            }
        }
    }

    private void boulder(Blocks b, int x, int z, int radius, int height) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > radius + 0.3) {
                    continue;
                }
                int h = (int) Math.round(height * (1 - d / (radius + 1.2))) + (b.chance(0.3) ? 1 : 0);
                for (int y = 1; y <= h; y++) {
                    b.set(x + dx, y, z + dz, b.pick("tuff", "andesite", "cobbled_deepslate", "stone", "mossy_cobblestone"));
                }
            }
        }
    }

    /** 원작 정글짐 벽 재료. */
    private String gymWall(Blocks b) {
        return b.pick("stone_bricks", "cracked_stone_bricks", "mossy_stone_bricks", "tuff_bricks", "andesite");
    }

    /** 벽 한 줄. height 칸 높이, 위는 들쭉날쭉. */
    private void wallLine(Blocks b, int x1, int z1, int x2, int z2, int height) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                int h = height - (b.chance(0.2) ? 1 : 0);
                for (int y = 1; y <= Math.max(2, h); y++) {
                    b.set(x, y, z, gymWall(b));
                }
            }
        }
    }

    /** 벽 안의 넘을 수 있는 창틀: 아래 한 칸만 남기고 위 두 칸을 뚫는다. */
    private void window(Blocks b, int x, int z, String sill) {
        b.set(x, 1, z, sill);
        b.set(x, 2, z, "air");
        b.set(x, 3, z, "air");
        point(Arena.Kind.WINDOW, b, x, 1, z);
    }

    /** 판자 자리: 양옆이 막힌 한 칸 통로. */
    private void pallet(Blocks b, int x, int z) {
        b.set(x, 1, z, "air");
        b.set(x, 2, z, "air");
        point(Arena.Kind.PALLET, b, x, 1, z);
    }

    // ------------------------------------------------------------------ 추격 구역

    private void gymT(Blocks b) {
        wallLine(b, 2, 4, 13, 4, 3);
        wallLine(b, 8, 5, 8, 10, 3);
        wallLine(b, 7, 12, 9, 12, 3);
        window(b, 4, 4, "stone_brick_wall");
        pallet(b, 8, 11);
        b.set(12, 1, 6, "barrel[facing=up]");
        if (b.chance(0.5)) {
            tires(b, 3, 7, 2);
        }
    }

    private void gymL(Blocks b) {
        wallLine(b, 2, 3, 10, 3, 3);
        wallLine(b, 10, 4, 10, 11, 3);
        wallLine(b, 2, 5, 2, 6, 3);
        window(b, 10, 7, "stone_brick_wall");
        pallet(b, 2, 4);
        bush(b, 6, 8, 1);
    }

    private void junk(Blocks b) {
        car(b, 2, 1, 3, true, true);
        car(b, 2, 1, 6, true, true);
        car(b, 3, 3, 4, true, false);
        car(b, 9, 1, 6, false, true);
        tires(b, 10, 5, 2);
        tires(b, 12, 12, 3);
        tires(b, 13, 12, 1);
        // 두 더미 사이 한 칸 통로에 판자
        for (int z = 6; z <= 8; z++) {
            b.set(8, 1, z, "air");
            b.set(8, 2, z, "air");
        }
        pallet(b, 8, 7);
    }

    private void logs(Blocks b, boolean withPallet) {
        for (int x = 2; x <= 9; x++) {
            for (int z = 4; z <= 6; z++) {
                int h = 2 + (z == 5 ? 1 : 0) - (x == 9 && b.chance(0.5) ? 1 : 0);
                for (int y = 1; y <= h; y++) {
                    b.set(x, y, z, b.pick("spruce_log[axis=x]", "oak_log[axis=x]", "dark_oak_log[axis=x]"));
                }
            }
        }
        for (int x = 11; x <= 13; x++) {
            for (int z = 4; z <= 9; z++) {
                for (int y = 1; y <= 2; y++) {
                    b.set(x, y, z, b.pick("spruce_log[axis=z]", "oak_log[axis=z]"));
                }
            }
        }
        if (withPallet) {
            pallet(b, 10, 5);
        } else {
            b.set(10, 1, 5, "spruce_log[axis=x]");
            b.set(4, 1, 11, "stonecutter");
            b.set(5, 1, 11, "grindstone[face=floor,facing=east]");
        }
        b.set(6, 1, 8, "spruce_slab[type=bottom]");
    }

    private void brickWindow(Blocks b) {
        for (int x = 3; x <= 12; x++) {
            int h = 3 + (x >= 5 && x <= 9 ? 1 : 0) - (b.chance(0.25) ? 1 : 0);
            for (int y = 1; y <= h; y++) {
                b.set(x, y, 7, b.pick("bricks", "mud_bricks", "cracked_stone_bricks", "packed_mud"));
            }
        }
        window(b, 7, 7, "brick_wall");
        b.set(8, 4, 7, "bricks");
        b.set(6, 4, 7, "bricks");
        b.set(7, 4, 7, "brick_slab[type=top]");
        bush(b, 12, 10, 1);
    }

    // ------------------------------------------------------------------ 채움 구역

    private void rocks(Blocks b) {
        boulder(b, 5, 5, 2, 3);
        boulder(b, 11, 10, 2, 2);
        if (b.chance(0.5)) {
            boulder(b, 4, 12, 1, 2);
        }
    }

    private void trees(Blocks b) {
        int count = b.between(2, 4);
        for (int i = 0; i < count; i++) {
            int x = b.between(2, 13);
            int z = b.between(2, 13);
            deadTree(b, x, z, b.between(5, 9));
            if (b.chance(0.5)) {
                bush(b, x + 1, z + 1, 1);
            }
        }
    }

    private void crates(Blocks b) {
        int[][] stacks = {{3, 3}, {4, 3}, {3, 4}, {11, 9}, {12, 9}, {11, 10}, {7, 12}};
        for (int[] s : stacks) {
            int h = b.between(1, 3);
            for (int y = 1; y <= h; y++) {
                b.set(s[0], y, s[1], b.pick("barrel[facing=north]", "spruce_planks", "stripped_spruce_wood", "barrel[facing=east]"));
            }
        }
        b.set(8, 1, 5, "spruce_trapdoor[half=bottom,facing=north]");
        b.set(9, 1, 5, "spruce_trapdoor[half=bottom,facing=north]");
        barrel(b, 13, 4);
    }

    private void wreck(Blocks b) {
        car(b, 3, 1, 5, true, true);
        if (b.chance(0.6)) {
            car(b, 10, 1, 8, false, true);
        }
        tires(b, 4, 11, 1);
        tires(b, 5, 11, 2);
        b.set(7, 0, 10, "black_concrete");
        b.set(8, 0, 10, "black_concrete");
    }

    private void fence(Blocks b) {
        for (int x = 2; x <= 13; x++) {
            if (x == 7 || x == 8) {
                continue; // 지나갈 틈
            }
            boolean post = x % 4 == 2;
            b.set(x, 1, 6, post ? "spruce_fence[east=true,west=true]" : "iron_bars[east=true,west=true]");
            b.set(x, 2, 6, post ? "spruce_fence[east=true,west=true]" : "iron_bars[east=true,west=true]");
            if (post) {
                b.set(x, 3, 6, "spruce_fence");
            }
        }
        b.set(11, 1, 11, "spruce_fence[east=true]");
        b.set(11, 2, 11, "spruce_fence[east=true]");
        b.set(12, 1, 11, "iron_bars[west=true]");
        b.set(12, 2, 11, "iron_bars[west=true]");
        barrel(b, 4, 10);
        barrel(b, 5, 10);
    }

    private void tank(Blocks b) {
        int cx = 7;
        int cz = 7;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 && Math.abs(dz) == 2) {
                    continue;
                }
                for (int y = 1; y <= 4; y++) {
                    b.set(cx + dx, y, cz + dz, b.pick("waxed_weathered_copper", "waxed_exposed_copper", "waxed_oxidized_copper"));
                }
                b.set(cx + dx, 5, cz + dz, "waxed_weathered_cut_copper_slab[type=bottom]");
            }
        }
        for (int y = 1; y <= 4; y++) {
            b.set(cx + 3, y, cz, "ladder[facing=east]");
        }
        b.set(cx - 3, 1, cz, "waxed_weathered_cut_copper_stairs[facing=east]");
        b.set(12, 0, 12, "black_concrete");
    }

    private void grass(Blocks b) {
        bush(b, 4, 4, 1);
        bush(b, 11, 11, 2);
        if (b.chance(0.5)) {
            boulder(b, 11, 4, 1, 2);
        }
    }

    private void containers(Blocks b) {
        container(b, 2, 3, true);
        container(b, 3, 3, true, 3);
        container(b, 10, 8, false);
    }

    private void container(Blocks b, int x, int z, boolean alongX) {
        container(b, x, z, alongX, 0);
    }

    /** 컨테이너 7x3x3. lift 만큼 위에 얹는다. */
    private void container(Blocks b, int x, int z, boolean alongX, int lift) {
        String a = b.pick("red_terracotta", "blue_terracotta", "green_terracotta", "brown_terracotta");
        String c = a.replace("terracotta", "concrete");
        for (int l = 0; l < 7; l++) {
            for (int w = 0; w < 3; w++) {
                for (int y = 1 + lift; y <= 3 + lift; y++) {
                    int cx = alongX ? x + l : x + w;
                    int cz = alongX ? z + w : z + l;
                    if (lift > 0 && b.chance(0.1)) {
                        continue;
                    }
                    b.set(cx, y, cz, l % 2 == 0 ? a : c);
                }
            }
        }
    }

    // ------------------------------------------------------------------ 오두막과 탈출구

    private void shack(Blocks b) {
        // 벽 x 4..11, z 4..10, 높이 4. 문은 서쪽, 창틀은 북쪽, 판자는 동쪽 담과 사이.
        for (int x = 4; x <= 11; x++) {
            for (int z = 4; z <= 10; z++) {
                boolean edge = x == 4 || x == 11 || z == 4 || z == 10;
                boolean corner = (x == 4 || x == 11) && (z == 4 || z == 10);
                b.set(x, 0, z, b.pick("dark_oak_planks", "spruce_planks", "mud"));
                for (int y = 1; y <= 4; y++) {
                    if (corner) {
                        b.set(x, y, z, "dark_oak_log");
                    } else if (edge) {
                        b.set(x, y, z, b.pick("dark_oak_planks", "stripped_dark_oak_log[axis=y]", "spruce_planks"));
                    } else {
                        b.set(x, y, z, "air");
                    }
                }
            }
        }
        for (int x = 3; x <= 12; x++) {
            for (int z = 3; z <= 11; z++) {
                b.set(x, 5, z, (x + z) % 3 == 0 ? "dark_oak_slab[type=bottom]" : "spruce_slab[type=bottom]");
            }
        }
        for (int z = 6; z <= 7; z++) {
            for (int y = 1; y <= 3; y++) {
                b.set(4, y, z, "air");
            }
        }
        window(b, 8, 4, "mossy_cobblestone_wall");
        // 동쪽 담과 오두막 벽 사이 한 칸 통로
        for (int z = 2; z <= 7; z++) {
            for (int y = 1; y <= 3; y++) {
                b.set(13, y, z, b.pick("cobblestone", "mossy_cobblestone"));
            }
        }
        pallet(b, 12, 5);
        // 안: 어둡고, 거미줄과 핏자국
        point(Arena.Kind.LOCKER, b, 10, 1, 9);
        b.set(10, 1, 9, "iron_block");
        b.set(10, 2, 9, "iron_block");
        point(Arena.Kind.HOOK, b, 7, 2, 7);
        b.set(7, 1, 7, "stripped_dark_oak_log");
        b.set(7, 2, 7, "stripped_dark_oak_log");
        b.set(5, 4, 5, "cobweb");
        b.set(10, 4, 5, "cobweb");
        b.set(5, 4, 9, "cobweb");
        b.set(8, 4, 8, "iron_chain");
        b.set(8, 3, 8, "iron_chain");
        b.set(6, 1, 8, "redstone_wire");
        b.set(8, 1, 6, "redstone_wire");
        b.set(9, 1, 7, "redstone_wire");
        basement(b);
    }

    /**
     * 원작의 지하실: 오두막 아래 방, 갈고리 4개. 계단은 오두막 북쪽 줄(z=5)을 따라 동쪽에서 서쪽으로 내려간다.
     * 방 바닥 y=-6 (발 딛는 칸 -5), 천장은 오두막 바닥(y=0).
     */
    private void basement(Blocks b) {
        for (int x = 1; x <= 14; x++) {
            for (int z = 4; z <= 14; z++) {
                boolean edge = x == 1 || x == 14 || z == 4 || z == 14;
                b.set(x, -7, z, "deepslate_bricks");
                b.set(x, -6, z, edge ? "deepslate_bricks" : b.pick("cobbled_deepslate", "mossy_cobblestone", "deepslate_tiles"));
                for (int y = -5; y <= -1; y++) {
                    b.set(x, y, z, edge ? b.pick("deepslate_bricks", "cracked_deepslate_bricks", "mossy_stone_bricks") : "air");
                }
            }
        }
        // 계단 (z=5): 오두막 바닥을 뚫고 x=10 에서 x=5 로 한 칸씩 내려간다
        for (int i = 0; i <= 5; i++) {
            int x = 10 - i;
            b.set(x, 0, 5, "air");
            b.set(x, -1 - i, 5, "cobbled_deepslate_stairs[facing=east]");
            for (int y = -6; y < -1 - i; y++) {
                b.set(x, y, 5, "cobbled_deepslate");
            }
            for (int y = -i; y <= 0; y++) {
                b.set(x, y, 5, "air");
            }
        }
        b.set(4, -5, 5, "air");
        // 갈고리 4개 (원작처럼 지하실 갈고리는 희생돼도 부서지지 않는다)
        int[][] hooks = {{3, 8}, {12, 8}, {5, 12}, {10, 12}};
        for (int[] h : hooks) {
            b.set(h[0], -5, h[1], "stripped_dark_oak_log");
            b.set(h[0], -4, h[1], "stripped_dark_oak_log");
            point(Arena.Kind.HOOK, b, h[0], -4, h[1]);
        }
        // 희미한 등불과 핏자국, 거미줄
        b.set(7, -1, 9, "iron_chain");
        b.set(7, -2, 9, "lantern[hanging=true]");
        b.set(3, -1, 12, "cobweb");
        b.set(12, -1, 12, "cobweb");
        b.set(8, -5, 11, "redstone_wire");
        b.set(6, -5, 8, "redstone_wire");
        b.set(9, -5, 7, "redstone_wire");
    }

    private void gate(Blocks b, boolean west) {
        // 문은 담장에 4칸 (월드 z 22..25 / 102..105). 레버 상자는 문 옆 안쪽.
        int wallX = west ? -1 : W;
        int out = west ? -1 : 1;
        int z0 = west ? 22 : 102;
        Blocks w = whole();
        for (int z = z0; z <= z0 + 3; z++) {
            for (int y = 1; y <= 4; y++) {
                w.set(wallX, y, z, "iron_bars[north=true,south=true]");
            }
            w.set(wallX, 5, z, "polished_andesite");
            w.set(wallX, 6, z, "polished_andesite");
            w.set(wallX, 7, z, "andesite_wall");
        }
        for (int s : new int[] {z0 - 1, z0 + 4}) {
            for (int y = 1; y <= 7; y++) {
                w.set(wallX, y, s, "polished_andesite");
            }
            w.set(wallX + (west ? 1 : -1), 6, s, "redstone_lamp[lit=true]");
        }
        // 바깥 통로: 콘크리트 벽 사이로 빛이 새어 나온다.
        for (int d = 1; d <= 12; d++) {
            int x = wallX + out * d;
            for (int z = z0 - 1; z <= z0 + 4; z++) {
                w.set(x, 0, z, "gray_concrete");
                boolean side = z == z0 - 1 || z == z0 + 4;
                for (int y = 1; y <= 6; y++) {
                    w.set(x, y, z, side ? "gray_concrete" : y == 6 ? "gray_concrete" : "air");
                }
            }
        }
        int end = wallX + out * 13;
        for (int z = z0 - 1; z <= z0 + 4; z++) {
            for (int y = 0; y <= 6; y++) {
                w.set(end, y, z, "sea_lantern");
            }
        }
        for (int d = 2; d <= 11; d += 3) {
            w.set(wallX + out * d, 5, z0 + 1, "light[level=12]");
        }
        // 레버 상자
        int leverX = west ? 2 : W - 3;
        int leverZ = west ? z0 - 3 : z0 + 6;
        w.set(leverX, 1, leverZ, "lodestone");
        w.set(leverX, 2, leverZ, "air");
        points.add(new Point(Arena.Kind.GATE, leverX, FLOOR + 1, leverZ));
        levers.add(new int[] {leverX, leverZ});
        w.set(leverX + (west ? -1 : 1), 3, leverZ, "light[level=9]");
        // 탈출구 앞을 조금 가리는 잔해
        int px = west ? 6 : W - 7;
        for (int z = z0; z <= z0 + 3; z++) {
            w.set(px, 1, z + (west ? 3 : -3), b.pick("barrel[facing=up]", "spruce_planks"));
        }
    }

    // ------------------------------------------------------------------ 본관

    /** 본관 구역: 월드 x 48..95, z 48..79. 건물은 x 56..87, z 54..73 (32x20), 2층. */
    private void mainCompound() {
        Blocks b = whole();
        int x0 = 48;
        int z0 = 48;
        // 마당: 콘크리트 바닥
        for (int x = x0; x < x0 + 48; x++) {
            for (int z = z0; z < z0 + 32; z++) {
                b.set(x, 0, z, b.pick("gray_concrete", "andesite", "light_gray_concrete", "gravel", "coarse_dirt",
                        "polished_andesite"));
                for (int y = 1; y <= TOP; y++) {
                    if (!b.air(x, y, z)) {
                        b.set(x, y, z, "air");
                    }
                }
            }
        }
        building(56, 54);
        yards(b);
        genCandidates.add(new int[] {56 + 14, 54 + 11});
        hookCandidates.add(new int[] {91, 77});
        hookCandidates.add(new int[] {51, 50});
    }

    private void building(int bx0, int bz0) {
        Blocks b = brush(bx0, bz0, 0, false, 1);
        int wx = 31;
        int wz = 19;
        // 바닥
        for (int x = 0; x <= wx; x++) {
            for (int z = 0; z <= wz; z++) {
                b.set(x, 0, z, b.pick("polished_andesite", "smooth_stone", "andesite", "gray_concrete", "black_concrete"));
            }
        }
        // 바깥 벽
        for (int x = 0; x <= wx; x++) {
            for (int z = 0; z <= wz; z++) {
                boolean edgeX = x == 0 || x == wx;
                boolean edgeZ = z == 0 || z == wz;
                if (!edgeX && !edgeZ) {
                    continue;
                }
                boolean pillar = (edgeZ && x % 8 == 0) || (edgeX && (z == 0 || z == 10 || z == wz)) || x == wx && edgeZ;
                for (int y = 1; y <= 11; y++) {
                    String block;
                    if (pillar) {
                        block = "polished_basalt[axis=y]";
                    } else if (y == 1) {
                        block = b.pick("deepslate_bricks", "cracked_deepslate_bricks", "deepslate_bricks");
                    } else if (y == 6) {
                        block = "deepslate_tiles";
                    } else {
                        block = b.pick("waxed_weathered_cut_copper", "waxed_oxidized_cut_copper",
                                "waxed_exposed_cut_copper", "waxed_weathered_copper");
                    }
                    b.set(x, y, z, block);
                }
                b.set(x, 12, z, "deepslate_tiles");
                b.set(x, 13, z, "waxed_weathered_cut_copper_slab[type=bottom]");
            }
        }
        // 지붕 (몇 군데 뚫림)
        for (int x = 1; x < wx; x++) {
            for (int z = 1; z < wz; z++) {
                boolean hole = (x == 13 && z == 12) || (x == 14 && z == 12) || (x == 6 && z == 15);
                b.set(x, 12, z, hole ? "air" : b.pick("deepslate_tiles", "cracked_deepslate_tiles", "deepslate_tile_slab[type=top]"));
            }
        }
        // 위층 장식 창 (못 나감: 아래에 턱)
        for (int x : new int[] {4, 12, 20, 27}) {
            for (int y = 8; y <= 9; y++) {
                b.set(x, y, 0, x == 12 ? "air" : "iron_bars[east=true,west=true]");
                b.set(x, y, wz, x == 20 ? "air" : "iron_bars[east=true,west=true]");
            }
        }
        for (int z : new int[] {5, 15}) {
            for (int y = 8; y <= 9; y++) {
                b.set(wx, y, z, "iron_bars[north=true,south=true]");
                b.set(0, y, z, z == 15 ? "air" : "iron_bars[north=true,south=true]");
            }
        }
        // 아래층 장식 창 (턱이 있어 못 넘음)
        for (int x : new int[] {24, 28}) {
            b.set(x, 3, wz, "iron_bars[east=true,west=true]");
            b.set(x, 4, wz, "iron_bars[east=true,west=true]");
        }
        // 차고 문 두 개 (남쪽), 반쯤 내려온 셔터
        for (int[] door : new int[][] {{3, 8}, {11, 16}}) {
            for (int x = door[0]; x <= door[1]; x++) {
                for (int y = 1; y <= 4; y++) {
                    b.set(x, y, wz, "air");
                }
                b.set(x, 4, wz, "iron_trapdoor[half=top,facing=south]");
                b.set(x, 5, wz, "deepslate_tiles");
            }
        }
        // 서쪽 옆문, 북쪽 뒷문 (사무실)
        for (int y = 1; y <= 3; y++) {
            b.set(0, y, 15, "air");
            b.set(0, y, 16, "air");
            b.set(29, y, 0, "air");
            b.set(30, y, 0, "air");
        }
        // 넘을 수 있는 창: 서쪽 벽, 동쪽 벽(사무실)
        winAt(b, 0, 6, "polished_deepslate_wall");
        winAt(b, wx, 12, "polished_deepslate_wall");

        // 차고와 사무실 사이 벽 (x=21), 1층은 문과 창틀, 2층은 문
        for (int z = 1; z < wz; z++) {
            for (int y = 1; y <= 11; y++) {
                if (y == 6) {
                    continue;
                }
                b.set(21, y, z, b.pick("deepslate_bricks", "polished_deepslate", "cracked_deepslate_bricks"));
            }
        }
        for (int y = 1; y <= 3; y++) {
            b.set(21, y, 15, "air");
            b.set(21, y, 16, "air");
        }
        for (int y = 7; y <= 9; y++) {
            b.set(21, y, 3, "air");
            b.set(21, y, 4, "air");
        }
        winAt(b, 21, 6, "polished_deepslate_wall");

        // 사무실 천장 = 2층 바닥 (x 22..30), 차고 위 중이층 (z 1..7)
        for (int x = 22; x < wx; x++) {
            for (int z = 1; z < wz; z++) {
                b.set(x, 6, z, b.pick("dark_oak_planks", "spruce_planks"));
            }
        }
        for (int x = 1; x <= 21; x++) {
            for (int z = 1; z <= 7; z++) {
                if (x >= 3 && x <= 8 && z <= 2) {
                    continue; // 계단 자리
                }
                b.set(x, 6, z, x == 21 ? "deepslate_tiles" : b.pick("spruce_planks", "dark_oak_planks", "stripped_spruce_wood"));
            }
        }
        // 중이층 난간. 가운데 두 칸은 뛰어내릴 수 있게 비운다.
        for (int x = 1; x <= 20; x++) {
            if (x == 13 || x == 14) {
                continue;
            }
            b.set(x, 7, 7, "dark_oak_fence");
        }
        // 계단 (북쪽 벽을 따라 동쪽으로 올라간다)
        for (int i = 0; i <= 5; i++) {
            for (int z = 1; z <= 2; z++) {
                b.set(3 + i, 1 + i, z, "dark_oak_stairs[facing=east]");
                for (int y = 1; y < 1 + i; y++) {
                    b.set(3 + i, y, z, "dark_oak_planks");
                }
            }
        }

        // 차고 안: 정비 구덩이 덮개, 차, 선반 줄(판자 루프), 작업대
        for (int x = 11; x <= 14; x++) {
            for (int z = 9; z <= 10; z++) {
                b.set(x, 0, z, "iron_trapdoor[half=top,facing=north]");
            }
        }
        car(b, 2, 1, 9, true, false);
        for (int x = 4; x <= 17; x++) {
            if (x == 10) {
                continue;
            }
            for (int y = 1; y <= 3; y++) {
                b.set(x, y, 14, y == 2 ? b.pick("barrel[facing=south]", "chiseled_bookshelf[facing=south]", "barrel[facing=north]")
                        : "spruce_planks");
            }
            b.set(x, 4, 14, "spruce_slab[type=bottom]");
        }
        pallet(b, 10, 14);
        b.set(1, 1, 9, "smithing_table");
        b.set(1, 1, 10, "anvil[facing=east]");
        b.set(1, 1, 11, "grindstone[face=floor,facing=east]");
        b.set(1, 1, 12, "barrel[facing=east]");
        b.set(18, 1, 17, "iron_block");
        b.set(18, 2, 17, "heavy_core");
        b.set(19, 1, 17, "anvil[facing=north]");
        for (int y = 1; y <= 2; y++) {
            b.set(1, y, 3, "barrel[facing=east]");
            b.set(1, y, 4, "barrel[facing=east]");
        }

        // 사무실: 로커 3, 책상, 서류함
        for (int x : new int[] {22, 24, 26}) {
            b.set(x, 1, 1, "iron_block");
            b.set(x, 2, 1, "iron_block");
            points.add(new Point(Arena.Kind.LOCKER, b.wx(x, 1), FLOOR + 1, b.wz(x, 1)));
        }
        for (int x = 25; x <= 28; x++) {
            b.set(x, 1, 9, "spruce_slab[type=top]");
        }
        b.set(26, 1, 10, "spruce_stairs[facing=north]");
        b.set(30, 1, 17, "barrel[facing=west]");
        b.set(30, 2, 17, "barrel[facing=west]");
        b.set(30, 1, 18, "barrel[facing=west]");
        b.set(23, 1, 17, "redstone_wire");

        // 2층 사무실: 로커 2, 발전기 자리, 상자
        for (int z : new int[] {14, 16}) {
            b.set(30, 7, z, "iron_block");
            b.set(30, 8, z, "iron_block");
            points.add(new Point(Arena.Kind.LOCKER, b.wx(30, z), FLOOR + 7, b.wz(30, z)));
        }
        genCandidates.add(new int[] {bx0 + 26, bz0 + 9, 7});
        b.set(23, 7, 17, "barrel[facing=up]");
        b.set(24, 7, 17, "spruce_planks");
        b.set(23, 8, 17, "barrel[facing=up]");
        b.set(15, 7, 2, "barrel[facing=up]");
        b.set(16, 7, 2, "barrel[facing=up]");
        b.set(16, 8, 2, "spruce_planks");

        // 조명: 몇 개 안 되는 등. 발전기를 다 고치면 켜지는 연출은 나중에.
        for (int[] l : new int[][] {{7, 12}, {16, 11}, {26, 5}}) {
            b.set(l[0], 11, l[1], "iron_chain");
            b.set(l[0], 10, l[1], "iron_chain");
            b.set(l[0], 9, l[1], "lantern[hanging=true]");
        }
        b.set(26, 5, 13, "light[level=7]");
        b.set(26, 10, 9, "light[level=8]");
        b.set(10, 10, 3, "lantern[hanging=true]");
        b.set(10, 11, 3, "iron_chain");

        // 지붕 위 물탱크
        for (int x = 24; x <= 28; x++) {
            for (int z = 12; z <= 16; z++) {
                boolean leg = (x == 24 || x == 28) && (z == 12 || z == 16);
                b.set(x, 13, z, leg ? "polished_basalt" : "air");
                b.set(x, 14, z, leg ? "polished_basalt" : "air");
                if (!((x == 24 || x == 28) && (z == 12 || z == 16))) {
                    for (int y = 15; y <= 17; y++) {
                        b.set(x, y, z, b.pick("spruce_planks", "stripped_spruce_wood", "spruce_planks"));
                    }
                }
            }
        }
    }

    private void winAt(Blocks b, int x, int z, String sill) {
        b.set(x, 1, z, sill);
        b.set(x, 2, z, "air");
        b.set(x, 3, z, "air");
        points.add(new Point(Arena.Kind.WINDOW, b.wx(x, z), FLOOR + 1, b.wz(x, z)));
    }

    private void yards(Blocks b) {
        // 북쪽: 컨테이너와 건물 벽 사이 한 칸 통로에 판자
        for (int x = 60; x <= 67; x++) {
            for (int z = 51; z <= 52; z++) {
                for (int y = 1; y <= 3; y++) {
                    b.set(x, y, z, x % 2 == 0 ? "red_terracotta" : "red_concrete");
                }
            }
        }
        b.set(63, 1, 53, "air");
        b.set(63, 2, 53, "air");
        points.add(new Point(Arena.Kind.PALLET, 63, FLOOR + 1, 53));
        // 서쪽: 견인차와 벽 사이 한 칸 통로에 판자 (서쪽 창틀과 이어지는 루프)
        for (int z = 58; z <= 65; z++) {
            for (int x = 52; x <= 54; x++) {
                b.set(x, 1, z, z == 59 || z == 63 ? "black_terracotta" : "white_terracotta");
                if (z <= 60) {
                    b.set(x, 2, z, x == 53 ? "white_terracotta" : "tinted_glass");
                    b.set(x, 3, z, "white_terracotta");
                } else {
                    b.set(x, 2, z, z == 65 ? "iron_bars[east=true,west=true]" : "air");
                }
            }
        }
        b.set(53, 2, 63, "iron_chain");
        points.add(new Point(Arena.Kind.PALLET, 55, FLOOR + 1, 62));
        // 동쪽: 연료 탱크 두 개와 드럼통
        for (int[] t : new int[][] {{91, 57}, {91, 70}}) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int y = 1; y <= 3; y++) {
                        b.set(t[0] + dx, y, t[1] + dz, b.pick("waxed_exposed_copper", "waxed_weathered_copper"));
                    }
                }
            }
        }
        barrel(b, 93, 63);
        barrel(b, 94, 64);
        // 남쪽: 차 한 대와 가로등
        car(b, 76, 1, 75, true, true);
        lamp(b, 60, 76);
        lamp(b, 88, 50);
        lamp(b, 50, 72);
    }

    private void lamp(Blocks b, int x, int z) {
        for (int y = 1; y <= 4; y++) {
            b.set(x, y, z, "dark_oak_fence");
        }
        b.set(x, 5, z, "dark_oak_slab[type=bottom]");
        b.set(x, 4, z + 1, "lantern[hanging=true]");
        b.set(x, 5, z + 1, "dark_oak_slab[type=bottom]");
    }

    // ------------------------------------------------------------------ 발전기, 갈고리, 시작 위치

    private void placeGenerators() {
        List<int[]> chosen = new ArrayList<>();
        List<int[]> main = new ArrayList<>();
        List<int[]> rest = new ArrayList<>();
        for (int[] c : genCandidates) {
            boolean inMain = c[0] >= 48 && c[0] < 96 && c[1] >= 48 && c[1] < 80;
            (inMain ? main : rest).add(c);
        }
        Collections.shuffle(main, random);
        Collections.shuffle(rest, random);
        if (!main.isEmpty()) {
            chosen.add(main.getFirst());
        }
        int target = 12;
        for (int pass = 0; pass < 2 && chosen.size() < target; pass++) {
            int spacing = pass == 0 ? 24 : 18;
            for (int[] c : rest) {
                if (chosen.size() >= target) {
                    break;
                }
                if ((c.length < 3 && !reach(c[0], c[1])) || chosen.contains(c) || tooClose(c, chosen, spacing) || nearLever(c, 20) || quadrantFull(c, chosen, 4)) {
                    continue;
                }
                chosen.add(c);
            }
        }
        Blocks b = whole();
        for (int[] c : chosen) {
            int y = c.length > 2 ? c[2] : 1;
            b.set(c[0], y, c[1], "furnace[facing=north]");
            points.add(new Point(Arena.Kind.GENERATOR, c[0], FLOOR + y, c[1]));
        }
        notes.add("발전기 자리 " + chosen.size() + "곳");
        gens = chosen;
    }

    private List<int[]> gens = List.of();

    private static boolean tooClose(int[] c, List<int[]> others, int distance) {
        for (int[] o : others) {
            double dx = c[0] - o[0];
            double dz = c[1] - o[1];
            if (dx * dx + dz * dz < distance * distance) {
                return true;
            }
        }
        return false;
    }

    private boolean nearLever(int[] c, int distance) {
        return tooClose(c, levers, distance);
    }

    private static boolean quadrantFull(int[] c, List<int[]> chosen, int max) {
        int q = quadrant(c);
        int n = 0;
        for (int[] o : chosen) {
            if (quadrant(o) == q) {
                n++;
            }
        }
        return n >= max;
    }

    private static int quadrant(int[] c) {
        return (c[0] < W / 2 ? 0 : 1) + (c[1] < D / 2 ? 0 : 2);
    }

    /** 맵 어디서든 가까운 곳에 갈고리가 있도록 고른다 (욕심쟁이 덮기). */
    private void placeHooks() {
        int radius = 24;
        List<int[]> samples = new ArrayList<>();
        for (int x = 2; x < W; x += 4) {
            for (int z = 2; z < D; z += 4) {
                samples.add(new int[] {x, z});
            }
        }
        List<int[]> fixed = new ArrayList<>();
        for (Point p : points) {
            // 지하실 갈고리는 땅 위를 덮지 않으므로 넓게 퍼뜨리는 계산에서 뺀다
            if (p.kind() == Arena.Kind.HOOK && p.y() >= FLOOR) {
                fixed.add(new int[] {p.x(), p.z()});
            }
        }
        List<int[]> chosen = new ArrayList<>(fixed);
        List<int[]> candidates = new ArrayList<>();
        for (int[] c : hookCandidates) {
            if (reach(c[0], c[1]) && !nearLever(c, 10) && !tooClose(c, gens, 6)) {
                candidates.add(c);
            }
        }
        while (true) {
            int[] best = null;
            int bestGain = 0;
            for (int[] c : candidates) {
                if (tooClose(c, chosen, 18)) {
                    continue;
                }
                int gain = 0;
                for (int[] s : samples) {
                    if (!tooClose(s, chosen, radius) && tooClose(s, List.<int[]>of(c), radius)) {
                        gain++;
                    }
                }
                if (gain > bestGain) {
                    bestGain = gain;
                    best = c;
                }
            }
            if (best == null || bestGain < 6) {
                break;
            }
            chosen.add(best);
        }
        Blocks b = whole();
        int placed = 0;
        for (int[] c : chosen) {
            if (fixed.contains(c)) {
                continue;
            }
            b.set(c[0], 1, c[1], "stripped_dark_oak_log");
            b.set(c[0], 2, c[1], "stripped_dark_oak_log");
            points.add(new Point(Arena.Kind.HOOK, c[0], FLOOR + 2, c[1]));
            placed++;
        }
        int uncovered = 0;
        for (int[] s : samples) {
            if (!tooClose(s, chosen, radius)) {
                uncovered++;
            }
        }
        notes.add("갈고리 " + (placed + fixed.size()) + "개 (멀리 떨어진 곳 " + uncovered + "군데)");
    }

    /**
     * 생존자는 네 모서리 가까이에서 시작한다. 점프가 없으므로 살인마 시작점에서 걸어서 갈 수 있고
     * 둘레 3x3이 모두 걸을 수 있는 칸 중 모서리에 가장 가까운 곳을 고른다.
     */
    private void spawns() {
        int[][] corners = {{5, 5}, {W - 6, 5}, {5, D - 6}, {W - 6, D - 6}};
        for (int[] corner : corners) {
            int[] best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int x = 1; x < W - 1; x++) {
                for (int z = 1; z < D - 1; z++) {
                    double d = Math.hypot(x - corner[0], z - corner[1]);
                    if (d >= bestDistance || !roomy(x, z)) {
                        continue;
                    }
                    bestDistance = d;
                    best = new int[] {x, z};
                }
            }
            if (best == null) {
                notes.add("생존자 시작 자리를 못 찾음");
                continue;
            }
            points.add(new Point(Arena.Kind.SURVIVOR, best[0], FLOOR + 1, best[1]));
        }
        points.add(new Point(Arena.Kind.KILLER, 70, FLOOR + 1, 77));
    }

    private boolean roomy(int x, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!reach(x + dx, z + dz)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 맵 안에서 (sx,sz)부터 점프 없이 걸어서 갈 수 있는 칸 (1층 높이만 본다). */
    private boolean[][] reach = new boolean[W][D];

    private boolean reach(int x, int z) {
        return x >= 0 && x < W && z >= 0 && z < D && reach[x][z];
    }

    private boolean[][] reachable(int sx, int sz) {
        boolean[][] seen = new boolean[W][D];
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        if (walkable(sx, sz)) {
            seen[sx][sz] = true;
            queue.add(new int[] {sx, sz});
        }
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            for (int[] st : steps) {
                int nx = c[0] + st[0];
                int nz = c[1] + st[1];
                if (nx < 0 || nx >= W || nz < 0 || nz >= D || seen[nx][nz] || !walkable(nx, nz)) {
                    continue;
                }
                seen[nx][nz] = true;
                queue.add(new int[] {nx, nz});
            }
        }
        int count = 0;
        for (boolean[] row : seen) {
            for (boolean b : row) {
                count += b ? 1 : 0;
            }
        }
        notes.add("걸을 수 있는 칸 " + (count * 100 / (W * D)) + "%");
        return seen;
    }

    /** 발 높이 칸이 낮은 턱(반 블록 이하)이고, 머리 높이 칸이 비어 있는지. */
    private boolean walkable(int x, int z) {
        var feet = world.getBlockAt(x, FLOOR + 1, z);
        var head = world.getBlockAt(x, FLOOR + 2, z);
        if (head.getType().isSolid()) {
            return false;
        }
        if (!feet.getType().isSolid()) {
            return true;
        }
        double top = feet.getBoundingBox().getMaxY() - feet.getY();
        return top <= 0.6 && !world.getBlockAt(x, FLOOR + 3, z).getType().isSolid();
    }

    /** 안개 바이옴을 맵 전체에 칠한다. 데이터팩이 없으면 아무것도 안 한다. */
    static boolean paintBiome(World world) {
        Biome fog = MapWorld.fogBiome();
        if (fog == null) {
            return false;
        }
        for (int x = -RING; x < W + RING; x += 4) {
            for (int z = -RING; z < D + RING; z += 4) {
                for (int y = FLOOR - 4; y <= FLOOR + TOP + 4; y += 4) {
                    world.setBiome(x, y, z, fog);
                }
            }
        }
        return true;
    }
}
