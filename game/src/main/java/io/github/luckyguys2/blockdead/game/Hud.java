package io.github.luckyguys2.blockdead.game;

import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/**
 * 리소스팩 글꼴(tools/make_hud.py)로 만드는 화면 표시. 모두 액션바 한 줄에 그린다.
 * 액션바 글자는 가운데 정렬되므로, 조각마다 공백 글자로 옮겨 그린 뒤 같은 만큼 되돌아와
 * 전체 폭을 0 으로 만든다. 그러면 기준점이 항상 화면 가운데가 된다.
 */
final class Hud {

    private static final Key HUD = Key.key("blockdead", "hud");
    private static final Key BAR = Key.key("blockdead", "bar");
    private static final int ICON_ADVANCE = 25;
    /** 기본 왼쪽 거리 (화면 가운데에서). /bd hud 로 사람마다 바꾼다. */
    static final int DEFAULT_LEFT = 214;
    private static final int BAR_WIDTH = 12 + 4 + 40 * 4;

    enum Icon {
        HEALTHY, INJURED, DYING, CARRIED, HOOKED, DEAD, ESCAPED, LOCKER, STAGE_0, STAGE_1, STAGE_2, GENERATOR, FRAME
    }

    record Row(String name, Icon icon, int hookStage) {}

    private Hud() {}

    /** 왼쪽 아래 발전기 수와 생존자 목록. left: 화면 가운데에서 왼쪽으로 떨어진 거리. 폭 0. */
    static Component board(List<Row> rows, int gensLeft, boolean powered, int left) {
        int iconX = -left;
        int stageX = iconX + 26;
        int nameX = iconX + 54;
        TextComponent.Builder b = Component.text();
        draw(b, iconX, glyph(4, Icon.GENERATOR), ICON_ADVANCE);
        String count = powered ? "EXIT" : String.valueOf(gensLeft);
        drawText(b, iconX + 28, count, 4, powered ? NamedTextColor.GOLD : NamedTextColor.WHITE);
        for (int i = 0; i < rows.size() && i < 4; i++) {
            Row row = rows.get(i);
            draw(b, iconX, glyph(i, row.icon()), ICON_ADVANCE);
            Icon stage = row.hookStage() <= 0 ? Icon.STAGE_0 : row.hookStage() == 1 ? Icon.STAGE_1 : Icon.STAGE_2;
            draw(b, stageX, glyph(i, stage), ICON_ADVANCE);
            TextColor color = row.icon() == Icon.DEAD ? NamedTextColor.DARK_GRAY
                    : row.icon() == Icon.ESCAPED ? NamedTextColor.GREEN : NamedTextColor.WHITE;
            drawText(b, nameX, row.name(), i, color);
        }
        return b.build();
    }

    private static final Key PERK = Key.key("blockdead", "perk");
    private static final int PERK_SIZE = 40;

    /**
     * 오른쪽 아래 퍼크 마름모 4개 (원작처럼 위, 왼쪽, 오른쪽, 아래). right: 화면 가운데에서 오른쪽 거리. 폭 0.
     * perks 의 순서대로 1~4번 자리. 비면 빈 마름모. colors 는 같은 순서로 (다 쓴 것은 어둡게, 켜짐은 노랗게).
     * fills 는 0~1 이면 원작처럼 빨간 빛이 아래에서 그만큼 차오른다 (쿨타임, 남은 효과 시간). 음수면 없음.
     */
    static Component perks(List<Perk> perks, List<TextColor> colors, List<Float> fills, int right) {
        TextComponent.Builder b = Component.text();
        int cx = right - 48;
        int half = PERK_SIZE / 2;
        int[][] places = {{cx - half, 0}, {cx - PERK_SIZE - 1, 1}, {cx + 1, 1}, {cx - half, 2}};
        for (int i = 0; i < 4; i++) {
            int index = i < perks.size() ? perks.get(i).ordinal() : Perk.values().length;
            TextColor color = i < colors.size() ? colors.get(i) : NamedTextColor.WHITE;
            int base = 0xE600 + places[i][1] * 32;
            draw(b, places[i][0], Component.text(String.valueOf((char) (base + index))).font(PERK).color(color),
                    PERK_SIZE + 1);
            float fill = i < fills.size() ? fills.get(i) : -1f;
            if (fill > 0f && i < perks.size()) {
                int step = Math.max(1, Math.min(10, Math.round(fill * 10)));
                draw(b, places[i][0], Component.text(String.valueOf((char) (base + Perk.values().length + 1 + step))).font(PERK)
                        .color(NamedTextColor.WHITE), PERK_SIZE + 1);
            }
        }
        return b.build();
    }

    /** 작업 진행 막대. 화면 가운데에 그리고 폭 0. kind: gen, heal, gate, rescue, kick, hook */
    static Component progress(String kind, double ratio, TextColor color) {
        return Component.text()
                .append(space(-BAR_WIDTH / 2))
                .append(bar(kind, ratio, color))
                .append(space(-BAR_WIDTH / 2))
                .build();
    }

    /** 과부하 게이지: 오른쪽 아래 퍼크 마름모 왼쪽에 작은 막대 (20칸). 폭 0. */
    static Component meter(double ratio, TextColor color, int right) {
        int width = 12 + 4 + 20 * 4;
        int x = right - 48 - 41 - 10 - width;
        TextComponent.Builder b = Component.text();
        b.append(space(x)).append(bar("saw", ratio, color, 20)).append(space(-x - width));
        return b.build();
    }

    private static Component bar(String kind, double ratio, TextColor color) {
        return bar(kind, ratio, color, 40);
    }

    private static Component bar(String kind, double ratio, TextColor color, int segments) {
        int filled = (int) Math.round(Math.max(0, Math.min(1, ratio)) * segments);
        char icon = switch (kind) {
            case "gen" -> '';
            case "heal" -> '';
            case "gate" -> '';
            case "rescue" -> '';
            case "kick" -> '';
            case "saw" -> '';
            default -> '';
        };
        return Component.text()
                .append(Component.text(String.valueOf(icon)).font(BAR).color(NamedTextColor.WHITE))
                .append(space(4))
                .append(Component.text("".repeat(filled)).font(BAR).color(color))
                .append(Component.text("".repeat(segments - filled)).font(BAR).color(NamedTextColor.WHITE))
                .build();
    }

    private static Component glyph(int row, Icon icon) {
        return Component.text(String.valueOf((char) (0xE300 + row * 16 + icon.ordinal())))
                .font(HUD).color(NamedTextColor.WHITE);
    }

    private static void draw(TextComponent.Builder b, int x, Component glyph, int advance) {
        b.append(space(x)).append(glyph).append(space(-x - advance));
    }

    private static void drawText(TextComponent.Builder b, int x, String text, int row, TextColor color) {
        String safe = text.replaceAll("[^\\x20-\\x7E]", "?");
        b.append(space(x))
                .append(Component.text(safe).font(Key.key("blockdead", "hud_text" + row)).color(color))
                .append(space(-x - width(safe)));
    }

    /** 공백 글자로 px 만큼 옮긴다 (음수면 왼쪽). 2의 거듭제곱 조합. */
    static Component space(int px) {
        StringBuilder s = new StringBuilder();
        int base = px >= 0 ? 0xE400 : 0xE410;
        int left = Math.abs(px);
        for (int k = 9; k >= 0; k--) {
            while (left >= (1 << k)) {
                s.append((char) (base + k));
                left -= 1 << k;
            }
        }
        return Component.text(s.toString()).font(HUD);
    }

    /** HUD 이름 글꼴은 글자 폭이 모두 7 (tools/make_hud.py 의 TEXT_ADVANCE). */
    static int width(String text) {
        return text.length() * 7;
    }
}
