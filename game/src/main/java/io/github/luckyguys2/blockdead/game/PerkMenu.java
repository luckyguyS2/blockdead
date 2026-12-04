package io.github.luckyguys2.blockdead.game;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import static net.kyori.adventure.text.Component.text;

/**
 * 퍼크 고르기 화면 (상자 54칸).
 * 위: 생존자 고른 4칸 / 생존자 퍼크 8개. 아래: 살인마 고른 4칸 / 살인마 퍼크 8개.
 * 퍼크를 누르면 넣고, 다시 누르면 뺀다.
 */
final class PerkMenu implements InventoryHolder {

    private static final int[] CHOSEN_ROW = {2, 4, 6, 8};
    private static final int LIST_ROW = 9;
    private static final int KILLER_OFFSET = 27;

    private final Player player;
    private final Inventory inventory;

    PerkMenu(Player player) {
        this.player = player;
        // 리소스팩의 배경 그림(blockdead:gui)을 제목 글자 자리에 그려 상자 화면 전체를 덮는다
        Component title = Component.text()
                .append(Hud.space(-8))
                .append(text("\uf100", NamedTextColor.WHITE).font(net.kyori.adventure.key.Key.key("blockdead", "gui")))
                .append(Hud.space(-177 + 8))
                .append(text("준비", NamedTextColor.GRAY))
                .build();
        this.inventory = Bukkit.createInventory(this, 54, title);
        draw();
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    static ItemStack book() {
        ItemStack stack = new ItemStack(Material.WRITABLE_BOOK);
        stack.setData(DataComponentTypes.ITEM_NAME, text("준비물 (퍼크 고르기)", NamedTextColor.GOLD));
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(List.of(
                plain("우클릭하면 퍼크를 고를 수 있습니다", NamedTextColor.GRAY))));
        return stack;
    }

    static boolean isBook(ItemStack stack) {
        if (stack == null || stack.getType() != Material.WRITABLE_BOOK) {
            return false;
        }
        Component name = stack.getData(DataComponentTypes.ITEM_NAME);
        return name != null && net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(name).startsWith("준비물");
    }

    private static Component plain(String s, NamedTextColor color) {
        return text(s, color).decoration(TextDecoration.ITALIC, false);
    }

    private void draw() {
        inventory.clear();
        for (boolean killer : new boolean[] {false, true}) {
            int base = killer ? KILLER_OFFSET : 0;
            List<Perk> chosen = Perk.chosen(player.getUniqueId(), killer);
            ItemStack label = new ItemStack(killer ? Material.NETHERITE_AXE : Material.TOTEM_OF_UNDYING);
            label.setData(DataComponentTypes.ITEM_NAME, text(killer ? "살인마 퍼크" : "생존자 퍼크",
                    killer ? NamedTextColor.RED : NamedTextColor.GREEN));
            label.setData(DataComponentTypes.LORE, ItemLore.lore(List.of(
                    plain("아래에서 " + Perk.SLOTS + "개까지 고르세요 (" + chosen.size() + "/" + Perk.SLOTS + ")",
                            NamedTextColor.GRAY))));
            inventory.setItem(base, label);
            for (int i = 0; i < Perk.SLOTS; i++) {
                inventory.setItem(base + CHOSEN_ROW[i], i < chosen.size() ? icon(chosen.get(i), true, true) : empty());
            }
            List<Perk> all = Perk.of(killer);
            for (int i = 0; i < all.size(); i++) {
                inventory.setItem(base + LIST_ROW + i, icon(all.get(i), chosen.contains(all.get(i)), false));
            }
        }
    }

    private static ItemStack empty() {
        ItemStack stack = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        stack.setData(DataComponentTypes.ITEM_MODEL, net.kyori.adventure.key.Key.key("blockdead", "perk_empty"));
        stack.setData(DataComponentTypes.ITEM_NAME, text("빈 칸", NamedTextColor.DARK_GRAY));
        return stack;
    }

    private static ItemStack icon(Perk perk, boolean chosen, boolean inSlot) {
        ItemStack stack = new ItemStack(perk.icon);
        stack.setData(DataComponentTypes.ITEM_MODEL,
                net.kyori.adventure.key.Key.key("blockdead", "perk_" + perk.name().toLowerCase(java.util.Locale.ROOT)));
        stack.setData(DataComponentTypes.ITEM_NAME, text(perk.name, perk.killer ? NamedTextColor.RED : NamedTextColor.GREEN));
        List<Component> lore = new ArrayList<>();
        lore.add(plain(perk.original, NamedTextColor.DARK_GRAY));
        for (String line : perk.lines) {
            lore.add(plain(line, NamedTextColor.GRAY));
        }
        lore.add(Component.empty());
        lore.add(plain(inSlot || chosen ? "누르면 뺍니다" : "누르면 넣습니다", chosen ? NamedTextColor.YELLOW : NamedTextColor.AQUA));
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
        if (chosen) {
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return stack;
    }

    /** 칸을 눌렀을 때. */
    void click(int slot) {
        boolean killer = slot >= KILLER_OFFSET;
        int local = killer ? slot - KILLER_OFFSET : slot;
        List<Perk> chosen = Perk.chosen(player.getUniqueId(), killer);
        Perk picked = null;
        for (int i = 0; i < Perk.SLOTS; i++) {
            if (local == CHOSEN_ROW[i] && i < chosen.size()) {
                picked = chosen.get(i);
            }
        }
        List<Perk> all = Perk.of(killer);
        if (local >= LIST_ROW && local < LIST_ROW + all.size()) {
            picked = all.get(local - LIST_ROW);
        }
        if (picked == null) {
            return;
        }
        if (chosen.contains(picked)) {
            chosen.remove(picked);
            player.playSound(player, Sound.UI_BUTTON_CLICK, SoundCategory.PLAYERS, 0.6f, 0.8f);
        } else if (chosen.size() < Perk.SLOTS) {
            chosen.add(picked);
            player.playSound(player, Sound.ITEM_ARMOR_EQUIP_LEATHER, SoundCategory.PLAYERS, 1f, 1f);
        } else {
            player.playSound(player, Sound.BLOCK_NOTE_BLOCK_BASS, SoundCategory.PLAYERS, 0.8f, 0.6f);
            return;
        }
        try {
            Perk.save();
        } catch (IOException ignored) {
            // 저장 실패는 다음 저장 때 다시
        }
        draw();
    }
}
