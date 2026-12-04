package io.github.luckyguys2.blockdead.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * 생존자 봇 길찾기: 블록 격자 위 A*. 발 칸과 머리 칸이 비어 있고 발밑이 단단하면 설 수 있다.
 * 한 칸 오르내리기, 대각선(양옆이 트였을 때) 이동. 목표에 못 가면 가장 가까이 간 곳까지의 길을 준다.
 */
final class BotNav {

    private BotNav() {
    }

    private record Node(int x, int y, int z, double g, double f, Node parent) {
    }

    static boolean standable(World w, int x, int y, int z) {
        Block feet = w.getBlockAt(x, y, z);
        Block head = w.getBlockAt(x, y + 1, z);
        Block ground = w.getBlockAt(x, y - 1, z);
        return !feet.isCollidable() && !head.isCollidable() && ground.isCollidable();
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFF) << 42) | ((long) (y & 0xFFFFF) << 22) | (z & 0x3FFFFF);
    }

    /** from 에서 to 로 가는 발 블록들의 길 (from 제외). 길이 없으면 빈 목록. */
    static List<Location> find(World w, Location from, Location to, int maxNodes) {
        int sx = from.getBlockX();
        int sy = from.getBlockY();
        int sz = from.getBlockZ();
        // 시작이 살짝 떠 있거나 묻혀 있으면 가까운 설 자리로
        if (!standable(w, sx, sy, sz)) {
            if (standable(w, sx, sy + 1, sz)) {
                sy++;
            } else if (standable(w, sx, sy - 1, sz)) {
                sy--;
            }
        }
        int tx = to.getBlockX();
        int ty = to.getBlockY();
        int tz = to.getBlockZ();
        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        Map<Long, Double> best = new HashMap<>();
        Node start = new Node(sx, sy, sz, 0, h(sx, sy, sz, tx, ty, tz), null);
        open.add(start);
        best.put(key(sx, sy, sz), 0.0);
        Node closest = start;
        double closestH = start.f;
        int visited = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        while (!open.isEmpty() && visited < maxNodes) {
            Node n = open.poll();
            visited++;
            double hn = h(n.x, n.y, n.z, tx, ty, tz);
            if (hn < closestH) {
                closestH = hn;
                closest = n;
            }
            if (Math.abs(n.x - tx) <= 1 && Math.abs(n.z - tz) <= 1 && Math.abs(n.y - ty) <= 1) {
                closest = n;
                break;
            }
            for (int[] d : dirs) {
                int nx = n.x + d[0];
                int nz = n.z + d[1];
                boolean diagonal = d[0] != 0 && d[1] != 0;
                for (int dy : new int[] {0, 1, -1}) {
                    int ny = n.y + dy;
                    if (!standable(w, nx, ny, nz)) {
                        continue;
                    }
                    if (dy == 1 && w.getBlockAt(n.x, n.y + 2, n.z).isCollidable()) {
                        continue; // 머리 위가 막혀 못 오른다
                    }
                    if (diagonal && (!standable(w, n.x + d[0], ny, n.z) || !standable(w, n.x, ny, n.z + d[1]))) {
                        continue; // 모서리 끼임 방지
                    }
                    double g = n.g + (diagonal ? 1.414 : 1.0) + (dy != 0 ? 0.4 : 0);
                    long k = key(nx, ny, nz);
                    Double old = best.get(k);
                    if (old != null && old <= g) {
                        continue;
                    }
                    best.put(k, g);
                    open.add(new Node(nx, ny, nz, g, g + h(nx, ny, nz, tx, ty, tz), n));
                    break; // 같은 칸에서 높이 하나만
                }
            }
        }
        List<Location> path = new ArrayList<>();
        for (Node n = closest; n != null && n != start; n = n.parent) {
            path.add(new Location(w, n.x, n.y, n.z));
        }
        Collections.reverse(path);
        return path;
    }

    private static double h(int x, int y, int z, int tx, int ty, int tz) {
        int dx = Math.abs(x - tx);
        int dz = Math.abs(z - tz);
        return Math.max(dx, dz) + 0.414 * Math.min(dx, dz) + Math.abs(y - ty);
    }
}
