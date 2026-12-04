package io.github.luckyguys2.blockdead.game;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.bukkit.World;
import org.bukkit.block.Block;

/** 지은 맵을 위에서 본 그림 두 장: 지붕까지 보이는 것과 1층 평면도. */
final class MapPreview {

    private static final int S = 5;
    private static final int M = 8;

    private MapPreview() {}

    static void write(World world, List<Rustyard.Point> points, Path folder) throws IOException {
        Files.createDirectories(folder);
        ImageIO.write(render(world, points, Rustyard.FLOOR + Rustyard.TOP, true), "png",
                folder.resolve("rustyard-top.png").toFile());
        ImageIO.write(render(world, points, Rustyard.FLOOR + 4, false), "png",
                folder.resolve("rustyard-plan.png").toFile());
    }

    private static BufferedImage render(World world, List<Rustyard.Point> points, int fromY, boolean shade) {
        int x0 = -M;
        int z0 = -M;
        int w = Rustyard.W + M * 2;
        int d = Rustyard.D + M * 2;
        BufferedImage image = new BufferedImage(w * S, d * S, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                int wx = x + x0;
                int wz = z + z0;
                Color color = new Color(20, 20, 24);
                for (int y = fromY; y >= Rustyard.FLOOR - 1; y--) {
                    Block block = world.getBlockAt(wx, y, wz);
                    if (block.getType().isAir() || block.getType().name().equals("LIGHT")) {
                        continue;
                    }
                    org.bukkit.Color c = block.getBlockData().getMapColor();
                    int r = c.getRed();
                    int gr = c.getGreen();
                    int bl = c.getBlue();
                    if (r + gr + bl < 10) {
                        r = gr = bl = 40;
                    }
                    double light = shade ? 0.55 + 0.45 * Math.min(1, (y - Rustyard.FLOOR) / 8.0) : 1;
                    if (!shade && y > Rustyard.FLOOR) {
                        // 평면도: 벽과 물건은 진하게, 바닥은 흐리게
                        light = 0.75;
                    } else if (!shade) {
                        light = 0.45;
                    }
                    color = new Color(clamp(r * light), clamp(gr * light), clamp(bl * light));
                    break;
                }
                g.setColor(color);
                g.fillRect(x * S, z * S, S, S);
            }
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(255, 255, 255, 40));
        for (int c = 0; c <= Rustyard.COLS; c++) {
            g.drawLine((c * Rustyard.T - x0) * S, -z0 * S, (c * Rustyard.T - x0) * S, (Rustyard.D - z0) * S);
        }
        for (int r = 0; r <= Rustyard.ROWS; r++) {
            g.drawLine(-x0 * S, (r * Rustyard.T - z0) * S, (Rustyard.W - x0) * S, (r * Rustyard.T - z0) * S);
        }
        g.setStroke(new BasicStroke(2));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        for (Rustyard.Point p : points) {
            int px = (p.x() - x0) * S + S / 2;
            int pz = (p.z() - z0) * S + S / 2;
            Color c = switch (p.kind()) {
                case GENERATOR -> new Color(255, 200, 40);
                case HOOK -> new Color(230, 40, 40);
                case PALLET -> new Color(200, 130, 60);
                case WINDOW -> new Color(60, 200, 230);
                case LOCKER -> new Color(190, 190, 200);
                case GATE -> new Color(60, 230, 90);
                case KILLER -> new Color(255, 60, 160);
                case SURVIVOR -> Color.WHITE;
                default -> Color.GRAY;
            };
            g.setColor(Color.BLACK);
            g.fillOval(px - 6, pz - 6, 12, 12);
            g.setColor(c);
            g.fillOval(px - 5, pz - 5, 10, 10);
            if (p.y() > Rustyard.FLOOR + 3) {
                g.setColor(Color.BLACK);
                g.drawString("2F", px + 6, pz + 4);
            }
        }
        g.dispose();
        return image;
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, v));
    }
}
