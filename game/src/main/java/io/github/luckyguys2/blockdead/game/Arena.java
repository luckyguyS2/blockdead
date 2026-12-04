package io.github.luckyguys2.blockdead.game;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;

/** 맵 하나에 등록한 위치들. */
final class Arena {

    enum Kind {
        GENERATOR("gen", "발전기", true, true),
        HOOK("hook", "갈고리", true, true),
        GATE("gate", "탈출구 레버", true, true),
        PALLET("pallet", "판자 자리", true, false),
        WINDOW("window", "창틀", true, true),
        LOCKER("locker", "로커", true, true),
        KILLER("killer", "살인마 시작", false, false),
        SURVIVOR("survivor", "생존자 시작", false, false),
        LOBBY("lobby", "끝난 뒤 이동", false, false);

        final String id;
        final String label;
        /** true 면 블록 좌표로 저장한다. */
        final boolean block;
        /** true 면 바라보는 블록을, false 면 서 있는 자리를 등록한다. */
        final boolean look;

        Kind(String id, String label, boolean block, boolean look) {
            this.id = id;
            this.label = label;
            this.block = block;
            this.look = look;
        }

        static Kind of(String id) {
            for (Kind kind : values()) {
                if (kind.id.equalsIgnoreCase(id)) {
                    return kind;
                }
            }
            return null;
        }
    }

    final String name;
    final String worldName;
    private final Map<Kind, List<double[]>> points = new EnumMap<>(Kind.class);

    Arena(String name, String worldName) {
        this.name = name;
        this.worldName = worldName;
        for (Kind kind : Kind.values()) {
            points.put(kind, new ArrayList<>());
        }
    }

    static boolean validName(String name) {
        return name.matches("[a-z0-9_-]{1,32}");
    }

    World world() {
        return Bukkit.getWorld(worldName);
    }

    int count(Kind kind) {
        return points.get(kind).size();
    }

    /** 등록에 실패하면 이유를 돌려준다. */
    String add(Kind kind, Location at) {
        if (!at.getWorld().getName().equals(worldName)) {
            return "이 맵은 " + worldName + " 월드에 있습니다.";
        }
        if (kind.block && index(kind, at.getBlock()) >= 0) {
            return "이미 등록된 블록입니다.";
        }
        double[] point = kind.block
                ? new double[] {at.getBlockX(), at.getBlockY(), at.getBlockZ(), 0, 0}
                : new double[] {at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch()};
        if (kind == Kind.LOBBY) {
            points.get(kind).clear();
        }
        points.get(kind).add(point);
        return null;
    }

    List<Location> locations(Kind kind) {
        World world = world();
        List<Location> out = new ArrayList<>();
        for (double[] p : points.get(kind)) {
            out.add(new Location(world, p[0], p[1], p[2], (float) p[3], (float) p[4]));
        }
        return out;
    }

    Location location(Kind kind) {
        List<Location> list = locations(kind);
        return list.isEmpty() ? null : list.getFirst();
    }

    int index(Kind kind, Block block) {
        if (!block.getWorld().getName().equals(worldName)) {
            return -1;
        }
        List<double[]> list = points.get(kind);
        for (int i = 0; i < list.size(); i++) {
            double[] p = list.get(i);
            if ((int) p[0] == block.getX() && (int) p[1] == block.getY() && (int) p[2] == block.getZ()) {
                return i;
            }
        }
        return -1;
    }

    /** at 에서 radius 안의 가장 가까운 위치를 지운다. 지운 종류의 이름, 없으면 null. */
    String removeNearest(Location at, double radius) {
        Kind bestKind = null;
        int bestIndex = -1;
        double best = radius * radius;
        for (Kind kind : Kind.values()) {
            List<double[]> list = points.get(kind);
            for (int i = 0; i < list.size(); i++) {
                double[] p = list.get(i);
                double offset = kind.block ? 0.5 : 0;
                double dx = p[0] + offset - at.getX();
                double dy = p[1] + offset - at.getY();
                double dz = p[2] + offset - at.getZ();
                double distance = dx * dx + dy * dy + dz * dz;
                if (distance <= best) {
                    best = distance;
                    bestKind = kind;
                    bestIndex = i;
                }
            }
        }
        if (bestKind == null) {
            return null;
        }
        points.get(bestKind).remove(bestIndex);
        return bestKind.label;
    }

    /** 경기를 시작할 수 없는 이유들. 비어 있으면 준비 완료. */
    List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (world() == null) {
            problems.add("월드 " + worldName + " 이(가) 켜져 있지 않습니다.");
        }
        need(problems, Kind.GENERATOR, 2);
        need(problems, Kind.HOOK, 1);
        need(problems, Kind.GATE, 1);
        need(problems, Kind.KILLER, 1);
        need(problems, Kind.SURVIVOR, 1);
        return problems;
    }

    private void need(List<String> problems, Kind kind, int minimum) {
        if (count(kind) < minimum) {
            problems.add(kind.label + " 최소 " + minimum + "개 필요 (지금 " + count(kind) + "개)");
        }
    }

    void write(YamlConfiguration yaml) {
        yaml.set("world", worldName);
        for (Kind kind : Kind.values()) {
            List<String> lines = new ArrayList<>();
            for (double[] p : points.get(kind)) {
                lines.add(String.format(Locale.ROOT, "%.3f %.3f %.3f %.1f %.1f", p[0], p[1], p[2], p[3], p[4]));
            }
            yaml.set("points." + kind.id, lines);
        }
    }

    static Arena read(String name, YamlConfiguration yaml) {
        Arena arena = new Arena(name, yaml.getString("world", "world"));
        for (Kind kind : Kind.values()) {
            for (String line : yaml.getStringList("points." + kind.id)) {
                String[] parts = line.trim().split("\\s+");
                double[] p = new double[5];
                for (int i = 0; i < 5 && i < parts.length; i++) {
                    p[i] = Double.parseDouble(parts[i]);
                }
                arena.points.get(kind).add(p);
            }
        }
        return arena;
    }
}
