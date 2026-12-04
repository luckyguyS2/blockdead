package io.github.luckyguys2.blockdead.game;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import io.github.luckyguys2.blockdead.api.ModuleContext;

/**
 * 원작의 엔티티 다리: 어둠 속 높은 곳에서 내려온 거미 다리 네 개가 갈고리에 걸린 생존자를 둘러싸고
 * 발톱 끝을 가슴에 겨눈다. 다리마다 마디(위, 아래)와 발톱을 따로 띄워 관절이 꺾이며 움직인다.
 * 모든 조각은 가슴 위치(chest)에 놓고 변환(이동, 회전, 늘이기)으로 자리를 잡는다.
 */
final class EntityLegs {

    private static final Vector3f UP = new Vector3f(0, 1, 0);
    private static final float[] WIDTH = {0.55f, 0.44f, 0.4f};

    private final Location chest;
    /** 다리 뿌리 (가슴 기준). 0번이 정면 위에서 찌르는 다리. */
    private final Vector3f[] bases;
    /** 발톱이 가슴으로 들어오는 방향 (가슴에서 바깥쪽). */
    private final Vector3f[] approach;
    private final List<ItemDisplay[]> parts = new ArrayList<>();
    private final float[] phase;

    EntityLegs(ModuleContext ctx, Location chest, float yawDegrees) {
        this.chest = chest.clone();
        this.chest.setYaw(0);
        this.chest.setPitch(0);
        double yaw = Math.toRadians(yawDegrees);
        // 바라보는 쪽(앞)과 오른쪽
        Vector3f f = new Vector3f((float) -Math.sin(yaw), 0, (float) Math.cos(yaw));
        Vector3f r = new Vector3f(-f.z, 0, f.x);
        // 다리는 모두 갈고리 기둥 꼭대기와 팔(사람 뒤 위)에서 자라 나와, 사람 앞쪽 위로 크게 휘어
        // 돌아온 뒤 발톱 끝이 가슴을 겨눈다 (원작처럼 처형대와 이어진 새장 모양).
        Vector3f back = new Vector3f(f).mul(-1);
        bases = new Vector3f[] {
                new Vector3f(back).mul(1.35f).add(new Vector3f(r).mul(0.25f)).add(0, 2.15f, 0),
                new Vector3f(back).mul(1.35f).add(new Vector3f(r).mul(-0.25f)).add(0, 2.15f, 0),
                new Vector3f(back).mul(0.5f).add(new Vector3f(r).mul(0.35f)).add(0, 1.95f, 0),
                new Vector3f(back).mul(0.5f).add(new Vector3f(r).mul(-0.35f)).add(0, 1.95f, 0),
        };
        approach = new Vector3f[] {
                new Vector3f(f).add(new Vector3f(r).mul(0.45f)).add(0, 0.35f, 0).normalize(),
                new Vector3f(f).add(new Vector3f(r).mul(-0.45f)).add(0, 0.35f, 0).normalize(),
                new Vector3f(r).add(new Vector3f(f).mul(0.5f)).add(0, 0.3f, 0).normalize(),
                new Vector3f(r).mul(-1).add(new Vector3f(f).mul(0.5f)).add(0, 0.3f, 0).normalize(),
        };
        phase = new float[bases.length];
        for (int i = 0; i < bases.length; i++) {
            phase[i] = ThreadLocalRandom.current().nextFloat() * 6.28f;
            ItemDisplay[] leg = new ItemDisplay[3];
            leg[0] = Models.spawn(ctx, this.chest, "entity_seg", 0f, 0.01f);
            leg[1] = Models.spawn(ctx, this.chest, "entity_seg", 0f, 0.01f);
            leg[2] = Models.spawn(ctx, this.chest, "entity_claw", 0f, 0.01f);
            for (ItemDisplay d : leg) {
                d.setBrightness(new Display.Brightness(6, 9));
                d.setViewRange(2f);
            }
            parts.add(leg);
        }
        // 처음엔 뿌리 근처에 접혀 있다가 내려온다
        for (int i = 0; i < bases.length; i++) {
            place(i, 2.4f, 0, 0);
        }
    }

    Location chest() {
        return chest.clone();
    }

    /** 뿌리 쪽 높은 곳 (연기 낼 자리). */
    Location base(int i) {
        Vector3f b = bases[i];
        return chest.clone().add(b.x, b.y, b.z);
    }

    int count() {
        return bases.length;
    }

    /**
     * 다리 i 의 발톱 끝을 가슴에서 뿌리 쪽으로 reach 만큼 떨어진 곳에 둔다 (음수면 몸을 뚫고 나간다).
     * wobble 은 꿈틀거림 크기, ticks 는 그 자세까지 걸리는 시간.
     */
    void place(int i, float reach, float wobble, int ticks) {
        Vector3f b = bases[i];
        Vector3f toward = approach[i];
        reach = Math.max(-0.7f, Math.min(reach, 2.4f));
        Vector3f tip = new Vector3f(toward).mul(reach);
        if (wobble > 0) {
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            tip.add((rnd.nextFloat() - 0.5f) * wobble, (rnd.nextFloat() - 0.5f) * wobble, (rnd.nextFloat() - 0.5f) * wobble);
        }
        // 무릎: 사람 앞(또는 옆) 위쪽 높이. 발톱이 멀리 있을수록 무릎도 바깥으로 밀린다
        float out = 1.45f + Math.max(0, reach) * 0.35f;
        Vector3f knee = new Vector3f(toward.x, 0, toward.z).normalize().mul(out).add(0, 1.75f + Math.max(0, reach) * 0.2f, 0);
        Vector3f toKnee = new Vector3f(knee).sub(tip);
        if (toKnee.lengthSquared() < 1e-4) {
            toKnee.set(0, 1, 0);
        }
        Vector3f joint = new Vector3f(tip).add(toKnee.normalize().mul(0.75f));
        ItemDisplay[] leg = parts.get(i);
        bone(leg[0], b, knee, WIDTH[0], ticks);
        bone(leg[1], knee, joint, WIDTH[1], ticks);
        bone(leg[2], joint, tip, WIDTH[2], ticks);
    }

    /** 이 마디를 from 에서 to 까지 이어지게 놓는다. 모델은 y 방향 한 칸 길이, 가운데가 원점. */
    private static void bone(ItemDisplay d, Vector3f from, Vector3f to, float width, int ticks) {
        if (d == null || !d.isValid()) {
            return;
        }
        Vector3f dir = new Vector3f(to).sub(from);
        float length = Math.max(0.05f, dir.length());
        Vector3f mid = new Vector3f(from).add(to).mul(0.5f);
        Quaternionf rot = new Quaternionf().rotationTo(UP, dir.normalize());
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(new Transformation(mid, rot, new Vector3f(width, length, width), new Quaternionf()));
    }

    void remove() {
        for (ItemDisplay[] leg : parts) {
            for (ItemDisplay d : leg) {
                if (d != null && d.isValid()) {
                    d.remove();
                }
            }
        }
        parts.clear();
    }

    boolean valid() {
        return !parts.isEmpty() && parts.get(0)[0] != null && parts.get(0)[0].isValid();
    }

    float phase(int i) {
        return phase[i];
    }
}
