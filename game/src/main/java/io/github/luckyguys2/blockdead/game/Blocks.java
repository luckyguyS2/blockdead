package io.github.luckyguys2.blockdead.game;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;

/**
 * 블록을 놓는 붓. 좌표는 붓의 원점에서 잰 값이고, 돌림(0~3, 시계 방향 90도씩)과 뒤집기를 적용한다.
 * 블록 모양은 "minecraft:oak_stairs[facing=east]" 같은 글자로 쓴다.
 */
final class Blocks {

    private static final Map<String, BlockData> CACHE = new HashMap<>();

    final World world;
    final int ox;
    final int oy;
    final int oz;
    /** 0~3. 지역 좌표를 시계 방향으로 90도씩 돌린다. */
    final int turn;
    final boolean flip;
    /** 돌리기 전 구역 크기. 돌린 뒤에도 같은 칸 안에 들어오게 한다. */
    final int size;
    final Random random;

    Blocks(World world, int ox, int oy, int oz, int turn, boolean flip, int size, Random random) {
        this.world = world;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        this.turn = turn & 3;
        this.flip = flip;
        this.size = size;
        this.random = random;
    }

    static BlockData data(String text) {
        return CACHE.computeIfAbsent(text.contains(":") ? text : "minecraft:" + text, key -> {
            try {
                return Bukkit.createBlockData(key);
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("블록 모양을 읽지 못함: " + key, error);
            }
        });
    }

    /** 지역 좌표 → 세계 좌표 x. */
    int wx(int x, int z) {
        int lx = flip ? size - 1 - x : x;
        return ox + switch (turn) {
            case 1 -> size - 1 - z;
            case 2 -> size - 1 - lx;
            case 3 -> z;
            default -> lx;
        };
    }

    int wz(int x, int z) {
        int lx = flip ? size - 1 - x : x;
        return oz + switch (turn) {
            case 1 -> lx;
            case 2 -> size - 1 - z;
            case 3 -> size - 1 - lx;
            default -> z;
        };
    }

    private BlockData orient(BlockData data) {
        if (!flip && turn == 0) {
            return data;
        }
        BlockData copy = data.clone();
        if (flip) {
            copy.mirror(Mirror.FRONT_BACK);
        }
        switch (turn) {
            case 1 -> copy.rotate(StructureRotation.CLOCKWISE_90);
            case 2 -> copy.rotate(StructureRotation.CLOCKWISE_180);
            case 3 -> copy.rotate(StructureRotation.COUNTERCLOCKWISE_90);
            default -> { }
        }
        return copy;
    }

    void set(int x, int y, int z, String text) {
        int wy = oy + y;
        if (wy < world.getMinHeight() || wy >= world.getMaxHeight()) {
            return;
        }
        world.getBlockAt(wx(x, z), wy, wz(x, z)).setBlockData(orient(data(text)), false);
    }

    String get(int x, int y, int z) {
        return world.getBlockAt(wx(x, z), oy + y, wz(x, z)).getType().getKey().getKey();
    }

    boolean air(int x, int y, int z) {
        return world.getBlockAt(wx(x, z), oy + y, wz(x, z)).getType().isAir();
    }

    /** 상자 모양으로 채운다 (양 끝 포함). */
    void fill(int x1, int y1, int z1, int x2, int y2, int z2, String text) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) {
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                    set(x, y, z, text);
                }
            }
        }
    }

    /** 여러 모양 중 하나를 고르게 섞어 채운다. 앞쪽일수록 자주 나온다. */
    void mix(int x1, int y1, int z1, int x2, int y2, int z2, String... palette) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) {
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                    set(x, y, z, pick(palette));
                }
            }
        }
    }

    String pick(String... palette) {
        // 앞쪽에 무게를 둔다: 첫째가 절반쯤 나온다.
        double r = random.nextDouble();
        int index = (int) Math.floor(r * r * palette.length);
        return palette[Math.min(index, palette.length - 1)];
    }

    boolean chance(double p) {
        return random.nextDouble() < p;
    }

    int between(int a, int b) {
        return a + random.nextInt(b - a + 1);
    }
}
