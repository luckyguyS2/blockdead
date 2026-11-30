package io.github.luckyguys2.blockdead.game;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** 경기 전 상태. 경기가 끝나면 그대로 돌려놓는다. */
record PlayerSnapshot(
        ItemStack[] contents, Location location, GameMode mode, float walkSpeed, int food, float saturation) {

    static PlayerSnapshot take(Player player) {
        ItemStack[] original = player.getInventory().getContents();
        ItemStack[] copy = new ItemStack[original.length];
        for (int i = 0; i < original.length; i++) {
            copy[i] = original[i] == null ? null : original[i].clone();
        }
        return new PlayerSnapshot(copy, player.getLocation(), player.getGameMode(),
                player.getWalkSpeed(), player.getFoodLevel(), player.getSaturation());
    }

    void restore(Player player, Location destination) {
        player.setGameMode(mode);
        player.getInventory().setContents(contents);
        player.setWalkSpeed(walkSpeed);
        player.setFoodLevel(food);
        player.setSaturation(saturation);
        player.teleport(destination != null && destination.getWorld() != null ? destination : location);
    }
}
