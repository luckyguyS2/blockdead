package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.ModuleContext;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

/**
 * 맵 전용 월드와 안개 데이터팩.
 * 데이터팩(바이옴)은 서버가 켜질 때만 읽히므로, 처음 한 번은 깔아 두고 재시작을 부탁한다.
 */
final class MapWorld {

    static final String WORLD = "bd_maps";
    static final NamespacedKey BIOME = new NamespacedKey("blockdead", "rustyard");
    /** 한밤중. */
    static final long NIGHT = 18000;

    private static final List<String> PACK_FILES = List.of(
            "pack.mcmeta",
            "data/blockdead/worldgen/biome/rustyard.json");

    private MapWorld() {}

    /** 안개 바이옴이 서버에 들어와 있는지. */
    static Biome fogBiome() {
        try {
            return RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).get(BIOME);
        } catch (RuntimeException error) {
            return null;
        }
    }

    /**
     * 데이터팩을 기본 월드의 datapacks 폴더에 깔거나 고친다.
     * @return 파일을 새로 쓰거나 바꿨으면 true (재시작이 필요)
     */
    static boolean installPack() throws IOException {
        World main = Bukkit.getWorlds().getFirst();
        Path pack = Bukkit.getWorldContainer().toPath().resolve(main.getName()).resolve("datapacks").resolve("blockdead");
        boolean changed = false;
        for (String file : PACK_FILES) {
            byte[] bytes;
            try (InputStream in = MapWorld.class.getClassLoader().getResourceAsStream("datapack/" + file)) {
                if (in == null) {
                    throw new IOException("데이터팩 파일이 jar 에 없습니다: " + file);
                }
                bytes = in.readAllBytes();
            }
            Path target = pack.resolve(file);
            if (Files.exists(target) && Arrays.equals(Files.readAllBytes(target), bytes)) {
                continue;
            }
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
            changed = true;
        }
        return changed;
    }

    /** 맵 월드를 켜고 (없으면 만들고) 밤으로 고정한다. */
    static World open(ModuleContext ctx) {
        World world = Bukkit.getWorld(WORLD);
        if (world == null) {
            Biome biome = fogBiome();
            WorldCreator creator = new WorldCreator(WORLD)
                    .environment(World.Environment.NORMAL)
                    .generator(new Empty())
                    .biomeProvider(new OneBiome(biome != null ? biome : Biome.PLAINS))
                    .generateStructures(false);
            world = creator.createWorld();
            if (world == null) {
                return null;
            }
        }
        world.setDifficulty(Difficulty.PEACEFUL);
        world.setSpawnLocation(new Location(world, 72.5, 65, 64.5));
        world.setStorm(false);
        world.setThundering(false);
        rule(world, false, "ADVANCE_TIME", "DO_DAYLIGHT_CYCLE");
        rule(world, false, "ADVANCE_WEATHER", "DO_WEATHER_CYCLE");
        rule(world, false, "SPAWN_MOBS", "DO_MOB_SPAWNING");
        rule(world, false, "SPAWN_PHANTOMS", "DO_INSOMNIA");
        world.setTime(NIGHT);
        World keep = world;
        // 규칙 이름이 버전마다 달라 실패해도 밤은 유지되게 시간을 계속 되돌린다.
        ctx.runTimer(() -> {
            if (Math.abs(keep.getTime() - NIGHT) > 40) {
                keep.setTime(NIGHT);
            }
        }, 20, 20);
        return world;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void rule(World world, boolean value, String... names) {
        for (String name : names) {
            try {
                Object rule = GameRule.class.getField(name).get(null);
                world.setGameRule((GameRule) rule, value);
                return;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 다음 이름을 시도한다.
            }
        }
    }

    /** 아무것도 만들지 않는 생성기. 바닥은 맵 생성기가 깐다. */
    static final class Empty extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 72.5, 65, 64.5);
        }
    }

    static final class OneBiome extends BiomeProvider {
        private final Biome biome;

        OneBiome(Biome biome) {
            this.biome = biome;
        }

        @Override
        public Biome getBiome(WorldInfo info, int x, int y, int z) {
            return biome;
        }

        @Override
        public List<Biome> getBiomes(WorldInfo info) {
            return List.of(biome);
        }
    }
}
