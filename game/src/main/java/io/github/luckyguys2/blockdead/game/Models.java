package io.github.luckyguys2.blockdead.game;

import io.github.luckyguys2.blockdead.api.ModuleContext;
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

    /** 판자: 세워 둔 상태는 통로 옆에 비스듬히, 내린 상태는 통로를 가로질러 눕힌다. */
    static void pallet(ItemDisplay display, boolean spanX, boolean down) {
        if (display == null || !display.isValid()) {
            return;
        }
        float yaw = spanX ? 0f : (float) (Math.PI / 2);
        Quaternionf rotation = new Quaternionf().rotateY(yaw);
        Vector3f translation;
        if (down) {
            rotation.rotateX((float) Math.toRadians(-80));
            translation = new Vector3f(0, -0.05f, 0);
        } else {
            rotation.rotateX((float) Math.toRadians(-18));
            translation = spanX ? new Vector3f(0, 0.1f, 0.62f) : new Vector3f(0.62f, 0.1f, 0);
        }
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(down ? 4 : 0);
        display.setTransformation(new Transformation(translation, rotation, new Vector3f(1f), new Quaternionf()));
    }
}
