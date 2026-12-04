package io.github.luckyguys2.blockdead.game;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** 원작 퍼크. 사람마다 생존자 4칸, 살인마 4칸을 골라 둔다 (perks.yml). */
enum Perk {
    // 생존자
    SPRINT_BURST(false, "전력 질주", "Sprint Burst", Material.FEATHER,
            "뛰기 시작하면 3초 동안 아주 빨라진다.", "그 뒤 40초 동안 지쳐서 다시 쓸 수 없다."),
    SELF_CARE(false, "자가 치유", "Self-Care", Material.GLISTERING_MELON_SLICE,
            "다쳤을 때 웅크리고 가만히 있으면 혼자 치료한다.", "속도는 남이 치료해 줄 때의 절반."),
    IRON_WILL(false, "강철 의지", "Iron Will", Material.IRON_INGOT,
            "다쳐도 신음 소리를 내지 않는다."),
    DECISIVE_STRIKE(false, "결정적인 일격", "Decisive Strike", Material.IRON_SWORD,
            "갈고리에서 풀려난 뒤 60초 안에 업히면 스킬 체크가 뜬다.", "성공하면 빠져나오고 살인마는 5초 기절. 한 번만."),
    BORROWED_TIME(false, "빌린 시간", "Borrowed Time", Material.CLOCK,
            "내가 구출해 준 동료의 구출 보호(인내, 10% 빠르게)가", "10초 더 길어진다."),
    KINDRED(false, "동족 의식", "Kindred", Material.ENDER_EYE,
            "내가 갈고리에 걸리면 동료들이 서로의 위치를 보고,", "갈고리 근처의 살인마도 보인다."),
    PROVE_THYSELF(false, "스스로를 증명하라", "Prove Thyself", Material.REDSTONE,
            "다른 생존자와 함께 발전기를 고치면", "수리가 15% 빨라진다."),
    ADRENALINE(false, "아드레날린", "Adrenaline", Material.SUGAR,
            "탈출구에 전기가 들어오면 한 단계 치료되고", "5초 동안 빨라진다."),
    // 살인마
    BBQ(true, "바비큐 앤 칠리", "Barbecue & Chili", Material.COOKED_BEEF,
            "갈고리에 걸 때마다 40칸보다 멀리 있는", "생존자의 위치가 4초 동안 보인다."),
    POP(true, "팝 고즈 더 위즐", "Pop Goes the Weasel", Material.JACK_O_LANTERN,
            "걸고 나서 45초 안에 처음 차는 발전기는", "진행도가 20% 더 깎인다."),
    UNNERVING(true, "불안한 존재감", "Unnerving Presence", Material.SPIDER_EYE,
            "공포 반경 안 생존자에게 스킬 체크가", "훨씬 자주 뜬다."),
    NURSES_CALLING(true, "간호사의 부름", "Nurse's Calling", Material.GHAST_TEAR,
            "28칸 안에서 치료하거나 치료받는", "생존자의 위치가 보인다."),
    BRUTAL_STRENGTH(true, "잔혹한 힘", "Brutal Strength", Material.ANVIL,
            "판자 부수기와 발전기 차기가 20% 빠르다."),
    ENDURING(true, "인내", "Enduring", Material.SHIELD,
            "판자 기절에서 50% 빨리 회복한다."),
    SLOPPY_BUTCHER(true, "엉성한 도살자", "Sloppy Butcher", Material.REDSTONE_BLOCK,
            "맞은 생존자는 핏자국을 더 흘리고", "치료가 25% 느려진다 (다 나을 때까지)."),
    CORRUPT_INTERVENTION(true, "부패한 개입", "Corrupt Intervention", Material.CRYING_OBSIDIAN,
            "시작할 때 살인마에게서 가장 먼 발전기 3개가", "120초 동안 막힌다."),
    // 2차 추가 (순서가 아이콘 번호라 맨 뒤에 붙인다)
    INNER_STRENGTH(false, "내면의 힘", "Inner Strength", Material.BONE,
            "토템을 정화하면 다음에 로커에 들어갔을 때", "10초 뒤 한 단계 치료된다."),
    HEX_RUIN(true, "저주: 폐허", "Hex: Ruin", Material.SKELETON_SKULL,
            "아무도 고치지 않는 발전기는 저절로", "빠르게 되돌아간다. 저주 토템이 정화되면 사라진다."),
    HEX_NOED(true, "저주: 피할 수 없는 죽음", "Hex: No One Escapes Death", Material.WITHER_SKELETON_SKULL,
            "발전기가 다 고쳐지면 남은 일반 토템 하나가 저주 토템이 되고,", "모든 생존자가 노출(한 대에 쓰러짐)되고 살인마가 4% 빨라진다.");

    final boolean killer;
    final String name;
    final String original;
    final Material icon;
    final String[] lines;

    Perk(boolean killer, String name, String original, Material icon, String... lines) {
        this.killer = killer;
        this.name = name;
        this.original = original;
        this.icon = icon;
        this.lines = lines;
    }

    static final int SLOTS = 4;

    static List<Perk> of(boolean killer) {
        List<Perk> out = new ArrayList<>();
        for (Perk p : values()) {
            if (p.killer == killer) {
                out.add(p);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 고른 것 저장

    private static final Map<UUID, List<Perk>> SURVIVOR = new HashMap<>();
    private static final Map<UUID, List<Perk>> KILLER = new HashMap<>();
    private static Path file;

    static void load(Path dataFolder) throws IOException, InvalidConfigurationException {
        file = dataFolder.resolve("perks.yml");
        SURVIVOR.clear();
        KILLER.clear();
        YamlConfiguration yaml = new YamlConfiguration();
        if (file.toFile().exists()) {
            yaml.load(file.toFile());
        }
        for (String key : yaml.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                SURVIVOR.put(id, parse(yaml.getStringList(key + ".survivor")));
                KILLER.put(id, parse(yaml.getStringList(key + ".killer")));
            } catch (IllegalArgumentException ignored) {
                // 잘못된 줄은 건너뛴다.
            }
        }
    }

    private static List<Perk> parse(List<String> names) {
        List<Perk> out = new ArrayList<>();
        for (String n : names) {
            try {
                Perk p = valueOf(n);
                if (!out.contains(p) && out.size() < SLOTS) {
                    out.add(p);
                }
            } catch (IllegalArgumentException ignored) {
                // 없어진 퍼크
            }
        }
        return out;
    }

    static void save() throws IOException {
        if (file == null) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        Set<UUID> ids = new java.util.HashSet<>(SURVIVOR.keySet());
        ids.addAll(KILLER.keySet());
        for (UUID id : ids) {
            yaml.set(id + ".survivor", SURVIVOR.getOrDefault(id, List.of()).stream().map(Enum::name).toList());
            yaml.set(id + ".killer", KILLER.getOrDefault(id, List.of()).stream().map(Enum::name).toList());
        }
        yaml.save(file.toFile());
    }

    static List<Perk> chosen(UUID id, boolean killer) {
        return (killer ? KILLER : SURVIVOR).computeIfAbsent(id, k -> new ArrayList<>());
    }

    /** 경기에서 쓸 퍼크 묶음. */
    static Set<Perk> loadout(UUID id, boolean killer) {
        Set<Perk> set = EnumSet.noneOf(Perk.class);
        set.addAll(chosen(id, killer));
        return set;
    }
}
