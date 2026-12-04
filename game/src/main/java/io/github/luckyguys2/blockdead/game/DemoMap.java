package io.github.luckyguys2.blockdead.game;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

/** /bd arena demo: 서 있는 자리를 가운데로 61x61 시험용 맵을 짓고 위치를 등록한다. */
final class DemoMap {

    static final int RADIUS = 30;
    static final int HEIGHT = 8;

    private static final int[][] GENERATORS = {
        {-20, -20}, {20, -20}, {-20, 20}, {20, 20}, {0, -22}, {0, 22}, {-22, 0}
    };
    private static final int[][] HOOKS = {{-10, -10}, {10, -10}, {-10, 10}, {10, 10}, {0, -12}, {0, 12}};
    private static final int[][] SURVIVORS = {{-25, -25}, {25, -25}, {-25, 25}, {25, 25}};
    private static final int[][] LOCKERS = {{-24, -8}, {24, 8}, {-8, 24}, {8, -24}};

    private DemoMap() {}

    static Arena build(Location center, String name) {
        World world = center.getWorld();
        int cx = center.getBlockX();
        int cz = center.getBlockZ();
        int floor = center.getBlockY() - 1;
        Arena arena = new Arena(name, world.getName());

        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                int noise = Math.floorMod(dx * 31 + dz * 17 + dx * dz, 7);
                Material ground = noise == 0 ? Material.COARSE_DIRT : noise == 1 ? Material.PODZOL : Material.GRASS_BLOCK;
                set(world, cx + dx, floor, cz + dz, ground);
                boolean border = Math.abs(dx) == RADIUS || Math.abs(dz) == RADIUS;
                for (int h = 1; h <= HEIGHT; h++) {
                    Material fill = border && h <= 4
                            ? (noise < 2 ? Material.MOSSY_COBBLESTONE : Material.COBBLESTONE)
                            : Material.AIR;
                    set(world, cx + dx, floor + h, cz + dz, fill);
                }
            }
        }

        // 추격할 때 돌아 나갈 벽과 기둥
        for (int i = -3; i <= 3; i++) {
            wall(world, cx - 15, floor, cz + i);
            wall(world, cx + 15, floor, cz + i);
            wall(world, cx + i, floor, cz - 15);
            wall(world, cx + i, floor, cz + 15);
        }
        int[][] pillars = {{-6, -20}, {6, 20}, {-20, 6}, {20, -6}, {-5, 5}, {5, -5}};
        for (int[] p : pillars) {
            for (int h = 1; h <= 3; h++) {
                set(world, cx + p[0], floor + h, cz + p[1], Material.OAK_LOG);
            }
        }

        // 벽 가운데의 창틀: 아래는 담장(못 넘음), 위는 뚫려 있다. 스페이스로 넘는다.
        int[][] windows = {{-15, 0}, {15, 0}, {0, -15}, {0, 15}};
        for (int[] w : windows) {
            set(world, cx + w[0], floor + 1, cz + w[1], Material.STONE_BRICK_WALL);
            set(world, cx + w[0], floor + 2, cz + w[1], Material.AIR);
            set(world, cx + w[0], floor + 3, cz + w[1], Material.AIR);
            arena.add(Arena.Kind.WINDOW, new Location(world, cx + w[0], floor + 1, cz + w[1]));
        }

        // 벽 끝과 기둥 사이 1칸 통로에 판자
        int[][][] palletGaps = {
            {{-15, 4}, {-15, 5}}, {{15, -4}, {15, -5}}, {{4, -15}, {5, -15}}, {{-4, 15}, {-5, 15}}
        };
        for (int[][] gap : palletGaps) {
            wall(world, cx + gap[1][0], floor, cz + gap[1][1]);
            arena.add(Arena.Kind.PALLET, new Location(world, cx + gap[0][0], floor + 1, cz + gap[0][1]));
        }

        for (int[] l : LOCKERS) {
            set(world, cx + l[0], floor + 1, cz + l[1], Material.IRON_BLOCK);
            set(world, cx + l[0], floor + 2, cz + l[1], Material.IRON_BLOCK);
            arena.add(Arena.Kind.LOCKER, new Location(world, cx + l[0], floor + 1, cz + l[1]));
        }

        for (int[] g : GENERATORS) {
            Location at = new Location(world, cx + g[0], floor + 1, cz + g[1]);
            set(world, at.getBlockX(), at.getBlockY(), at.getBlockZ(), Material.FURNACE);
            arena.add(Arena.Kind.GENERATOR, at);
        }

        for (int[] h : HOOKS) {
            set(world, cx + h[0], floor + 1, cz + h[1], Material.STRIPPED_DARK_OAK_LOG);
            set(world, cx + h[0], floor + 2, cz + h[1], Material.STRIPPED_DARK_OAK_LOG);
            set(world, cx + h[0], floor + 4, cz + h[1], Material.IRON_BARS);
            arena.add(Arena.Kind.HOOK, new Location(world, cx + h[0], floor + 2, cz + h[1]));
        }

        // 동쪽과 서쪽 벽의 탈출구. 레버 대신 자석석을 우클릭한다.
        for (int side : new int[] {-1, 1}) {
            int wallX = cx + side * RADIUS;
            for (int dz = -1; dz <= 1; dz++) {
                for (int h = 1; h <= 3; h++) {
                    // 옆 칸과 이어진 모양으로 놓아야 사이로 지나갈 수 없다.
                    world.getBlockAt(wallX, floor + h, cz + dz).setBlockData(
                            org.bukkit.Bukkit.createBlockData("minecraft:iron_bars[north=true,south=true]"), false);
                }
            }
            int switchX = wallX - side * 2;
            set(world, switchX, floor + 1, cz + 3, Material.LODESTONE);
            arena.add(Arena.Kind.GATE, new Location(world, switchX, floor + 1, cz + 3));
        }

        arena.add(Arena.Kind.KILLER, new Location(world, cx + 0.5, floor + 1, cz + 0.5));
        for (int[] s : SURVIVORS) {
            arena.add(Arena.Kind.SURVIVOR, new Location(world, cx + s[0] + 0.5, floor + 1, cz + s[1] + 0.5));
        }
        return arena;
    }

    private static void wall(World world, int x, int floor, int z) {
        for (int h = 1; h <= 3; h++) {
            set(world, x, floor + h, z, Material.STONE_BRICKS);
        }
    }

    private static void set(World world, int x, int y, int z, Material material) {
        if (y >= world.getMinHeight() && y < world.getMaxHeight()) {
            world.getBlockAt(x, y, z).setType(material, false);
        }
    }
}
