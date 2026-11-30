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
                    set(world, wallX, floor + h, cz + dz, Material.IRON_BARS);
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
