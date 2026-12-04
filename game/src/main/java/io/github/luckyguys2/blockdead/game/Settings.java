package io.github.luckyguys2.blockdead.game;

import org.bukkit.configuration.ConfigurationSection;

/** game.yml 의 숫자들. 원작 기본값을 기본으로 쓴다. */
record Settings(
        double repairSeconds,
        double kickSeconds,
        double kickPercent,
        double regression,
        int extraSpawned,
        int extraRequired,
        double healSeconds,
        double bleedSeconds,
        int wigglePresses,
        boolean survivorThirdPerson,
        double hookPhase,
        double rescueSeconds,
        double gateSeconds,
        double collapseSeconds,
        double escapeRadius,
        double killerSpeed,
        double hitCooldown,
        double palletBreakSeconds,
        double skillCheckSeconds,
        double killerScale,
        double palletStunSeconds) {

    static Settings from(ConfigurationSection c) {
        return new Settings(
                positive(c.getDouble("generator.repair-seconds", 90)),
                positive(c.getDouble("generator.kick-seconds", 1.8)),
                c.getDouble("generator.kick-percent", 5),
                c.getDouble("generator.regression-per-second", 0.25),
                c.getInt("generator.extra-spawned", 3),
                c.getInt("generator.extra-required", 1),
                positive(c.getDouble("survivor.heal-seconds", 16)),
                positive(c.getDouble("survivor.bleed-seconds", 240)),
                // 예전 기본값 25 가 남아 있는 설정 파일은 새 기본값 35 로 올린다
                Math.max(1, c.getInt("survivor.wiggle-presses", 35) == 25 ? 35 : c.getInt("survivor.wiggle-presses", 35)),
                c.getBoolean("survivor.third-person", true),
                positive(c.getDouble("hook.phase-seconds", 70)),
                positive(c.getDouble("hook.rescue-seconds", 1)),
                positive(c.getDouble("exit.open-seconds", 20)),
                positive(c.getDouble("exit.collapse-seconds", 120)),
                positive(c.getDouble("exit.escape-radius", 4)),
                positive(c.getDouble("killer.speed", 1.15)),
                positive(c.getDouble("killer.hit-cooldown", 2.7)),
                positive(c.getDouble("killer.pallet-break-seconds", 2.6)),
                positive(c.getDouble("generator.skill-check-every", 7)),
                Math.max(0.5, Math.min(1.5, c.getDouble("killer.scale", 1.12))),
                positive(c.getDouble("killer.pallet-stun-seconds", 2.0)));
    }

    private static double positive(double value) {
        return Math.max(0.05, value);
    }
}
