package io.github.luckyguys2.blockdead.game;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** plugins/BlockDead/arenas/이름.yml */
final class ArenaStore {

    private final Path folder;
    private final Map<String, Arena> arenas = new TreeMap<>();

    ArenaStore(Path dataFolder) {
        this.folder = dataFolder.resolve("arenas");
    }

    void load() throws IOException, InvalidConfigurationException {
        arenas.clear();
        if (!Files.isDirectory(folder)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.yml")) {
            for (Path file : files) {
                String name = file.getFileName().toString().replaceFirst("\\.yml$", "");
                YamlConfiguration yaml = new YamlConfiguration();
                yaml.load(file.toFile());
                arenas.put(name, Arena.read(name, yaml));
            }
        }
    }

    void save(Arena arena) throws IOException {
        Files.createDirectories(folder);
        YamlConfiguration yaml = new YamlConfiguration();
        arena.write(yaml);
        yaml.save(folder.resolve(arena.name + ".yml").toFile());
        arenas.put(arena.name, arena);
    }

    Arena get(String name) {
        return name == null ? null : arenas.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    List<String> names() {
        return new ArrayList<>(arenas.keySet());
    }
}
