package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.ModuleContext;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.Equippable;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 리소스팩의 모델(assets/blockdead/items)을 보여 주는 디스플레이 엔티티. */
final class Models {

    private Models() {}

    /**
     * 경기 중 손에 쥐는 아이템. 먹는 것처럼 '사용'할 수 있게 해 두어(끝나지 않음, 소리·입자 없음)
     * 우클릭을 누르고 있는 동안 서버는 isHandRaised 로, 리소스팩은 use_cycle 로 알 수 있다.
     */
    static ItemStack tool(String name, String label) {
        return tool(name, label, true);
    }

    /** usable 이 false 면 우클릭해도 '사용'이 시작되지 않는다 (작업 동작이 나오지 않음). */
    static ItemStack tool(String name, String label, boolean usable) {
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.setData(DataComponentTypes.ITEM_MODEL, Key.key("blockdead", name));
        stack.setData(DataComponentTypes.ITEM_NAME, Component.text(label));
        stack.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        if (!usable) {
            return stack;
        }
        stack.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable()
                .consumeSeconds(100000f)
                .animation(ItemUseAnimation.NONE)
                .sound(Key.key("blockdead", "silent"))
                .hasConsumeParticles(false)
                .build());
        return stack;
    }

    /** 살인마 손: 평소엔 오른손 망치 + 왼손 전기톱, 시동을 걸면 두 손으로 전기톱. 쿨타임 묶음으로 망치 던지기 동작을 낸다. */
    static ItemStack killerHands() {
        return killerHands(null);
    }

    /** motion: 1인칭 동작 (saw_hit, saw_bump, saw_miss, hammer_hit). 아이템 쿨타임 진행도에 맞춰 움직인다. */
    static ItemStack killerHands(String motion) {
        ItemStack stack = tool("killer_saw", "전기톱과 망치");
        if (motion != null) {
            stack.setData(DataComponentTypes.CUSTOM_MODEL_DATA,
                    io.papermc.paper.datacomponent.item.CustomModelData.customModelData().addString(motion).build());
        }
        stack.setData(DataComponentTypes.USE_COOLDOWN, io.papermc.paper.datacomponent.item.UseCooldown
                .useCooldown(0.05f).cooldownGroup(Key.key("blockdead", "hammer")).build());
        return stack;
    }

    /** 살인마 외형. slot: HEAD(가면 모델), CHEST/LEGS/FEET(작업복 장비 텍스처). */
    static ItemStack outfit(org.bukkit.inventory.EquipmentSlot slot) {
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.setData(DataComponentTypes.ITEM_NAME, Component.text("살인마"));
        stack.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        Equippable.Builder equip = Equippable.equippable(slot).dispensable(false).swappable(false);
        if (slot == org.bukkit.inventory.EquipmentSlot.HEAD) {
            stack.setData(DataComponentTypes.ITEM_MODEL, Key.key("blockdead", "killer_mask"));
        } else {
            stack.setData(DataComponentTypes.ITEM_MODEL, Key.key("blockdead", "killer_mask"));
            equip.assetId(Key.key("blockdead", "killer"));
        }
        stack.setData(DataComponentTypes.EQUIPPABLE, equip.build());
        return stack;
    }

    static ItemStack item(String name) {
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.editMeta(meta -> meta.setItemModel(NamespacedKey.fromString("blockdead:" + name)));
        return stack;
    }

    /** center 는 블록 가운데. yaw 는 라디안, 모델의 앞(-Z)이 향할 방향. */
    static ItemDisplay spawn(ModuleContext ctx, Location center, String name, float yaw, float scale) {
        Location at = center.clone();
        at.setYaw(0);
        at.setPitch(0);
        return ctx.track(at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(item(name));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            // 블록 안에 놓이므로 어둡게 보이지 않게 밝기를 고정한다.
            d.setBrightness(new Display.Brightness(12, 15));
            d.setTransformation(new Transformation(new Vector3f(),
                    new Quaternionf().rotateY(yaw), new Vector3f(scale), new Quaternionf()));
        }));
    }

    static void set(ItemDisplay display, String name) {
        if (display != null && display.isValid()) {
            display.setItemStack(item(name));
        }
    }

    /**
     * 판자. 원작처럼 세워 둔 상태는 통로 한쪽 벽에 붙어 똑바로 서 있고,
     * 내리면 통로를 가로질러 대각선으로 넘어가 막는다 (아래 끝은 처음 서 있던 쪽).
     * 모델은 길이 X, 폭 Y, 두께 Z. 먼저 눕히고(X축 90도) 통로를 가로지르는 축 둘레로 세운다.
     */
    static void pallet(ItemDisplay display, boolean spanX, boolean down) {
        if (display == null || !display.isValid()) {
            return;
        }
        float yaw = spanX ? 0f : (float) (Math.PI / 2);
        float tilt = (float) Math.toRadians(down ? 28 : 95);
        Quaternionf rotation = new Quaternionf().rotateY(yaw).rotateZ(tilt).rotateX((float) (Math.PI / 2));
        Vector3f translation = down ? new Vector3f(0, -0.05f, 0) : new Vector3f(-0.36f, 0.32f, 0);
        new Quaternionf().rotateY(yaw).transform(translation);
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(down ? 5 : 0);
        display.setTransformation(new Transformation(translation, rotation, new Vector3f(1f), new Quaternionf()));
    }
}
