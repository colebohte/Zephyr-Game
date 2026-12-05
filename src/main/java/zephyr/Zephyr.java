package zephyr;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class Zephyr {
    private Zephyr() { }

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--self-test")) {
            runSelfTests();
            return;
        }
        SwingUtilities.invokeLater(GameWindow::new);
    }

    private static void runSelfTests() {
        World world = new World(32, 24, 32, 8128L);
        check(world.get(16, 0, 16) != Block.AIR, "generated terrain has a solid base");
        world.set(3, 20, 3, Block.STONE);
        check(world.get(3, 20, 3) == Block.STONE, "blocks can be placed");
        check(world.get(-1, 5, 3) == Block.AIR, "out-of-bounds blocks are air");
        check(world.raycast(1.5, 20.5, 3.5, 1, 0, 0, 5).block == Block.STONE,
                "raycast selects a block");
        check(world.raycast(1.5, 20.5, 3.5, 0, 1, 0, 5) == null,
                "raycast misses empty space");
        System.out.println("Zephyr self-tests passed.");
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError("Failed: " + description);
    }

    private static final class GameWindow {
        private final JFrame frame = new JFrame("Zephyr");
        private final GamePanel panel = new GamePanel();

        GameWindow() {
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setContentPane(panel);
            frame.pack();
            frame.setMinimumSize(new Dimension(720, 480));
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            panel.requestFocusInWindow();
        }
    }

    private static final class GamePanel extends JPanel implements KeyListener {
        private final World world = new World(56, 24, 56, 42017L);
        private final boolean[] keys = new boolean[512];
        private final Block[] hotbar = {
                Block.GRASS, Block.DIRT, Block.STONE, Block.SAND, Block.WOOD, Block.LEAVES
        };
        private final Timer timer;
        private double x = world.width / 2.0 + 0.5;
        private double z = world.depth / 2.0 + 0.5;
        private double y = world.heightAt((int) x, (int) z) + 1.01;
        private double velocityY;
        private double yaw = 0.6;
        private double pitch = -0.12;
        private int selected;
        private int lastMouseX = -1;
        private int lastMouseY = -1;
        private long lastFrameNanos = System.nanoTime();

        GamePanel() {
            setPreferredSize(new Dimension(1100, 700));
            setFocusable(true);
            addKeyListener(this);
            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    if (e.getButton() == MouseEvent.BUTTON1) editTarget(false);
                    if (e.getButton() == MouseEvent.BUTTON3) editTarget(true);
                    lastMouseX = e.getX();
                    lastMouseY = e.getY();
                }

                @Override public void mouseReleased(MouseEvent e) {
                    lastMouseX = -1;
                    lastMouseY = -1;
                }

                @Override public void mouseDragged(MouseEvent e) {
                    if (lastMouseX >= 0) {
                        yaw += (e.getX() - lastMouseX) * 0.008;
                        pitch = clamp(pitch - (e.getY() - lastMouseY) * 0.008, -1.15, 1.15);
                    }
                    lastMouseX = e.getX();
                    lastMouseY = e.getY();
                }

                @Override public void mouseWheelMoved(MouseWheelEvent e) {
                    selected = Math.floorMod(selected + e.getWheelRotation(), hotbar.length);
                    repaint();
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
            timer = new Timer(16, event -> tick());
            timer.start();
        }

        private void tick() {
            long now = System.nanoTime();
            double dt = Math.min((now - lastFrameNanos) / 1_000_000_000.0, 0.05);
            lastFrameNanos = now;
            move(dt);
            repaint();
        }

        private void move(double dt) {
            double forward = axis(KeyEvent.VK_W, KeyEvent.VK_S);
            double sideways = axis(KeyEvent.VK_D, KeyEvent.VK_A);
            double length = Math.hypot(forward, sideways);
            if (length > 0) {
                forward /= length;
                sideways /= length;
                double speed = keys[KeyEvent.VK_CONTROL] ? 7.0 : 4.5;
                double dx = (Math.sin(yaw) * forward + Math.cos(yaw) * sideways) * speed * dt;
                double dz = (Math.cos(yaw) * forward - Math.sin(yaw) * sideways) * speed * dt;
                if (!collides(x + dx, y, z)) x += dx;
                if (!collides(x, y, z + dz)) z += dz;
            }

            if (keys[KeyEvent.VK_SPACE] && onGround()) velocityY = 7.0;
            if (keys[KeyEvent.VK_SHIFT]) velocityY = -5.0;
            velocityY -= 18.0 * dt;
            double nextY = y + velocityY * dt;
            if (velocityY < 0 && solidAtFeet(x, nextY, z)) {
                y = Math.floor(nextY) + 1.0;
                velocityY = 0;
            } else if (velocityY > 0 && collides(x, nextY, z)) {
                velocityY = 0;
            } else {
                y = nextY;
            }
        }

        private double axis(int positive, int negative) {
            return (keys[positive] ? 1 : 0) - (keys[negative] ? 1 : 0);
        }

        private boolean onGround() {
            return solidAtFeet(x, y - 0.04, z);
        }

        private boolean solidAtFeet(double px, double py, double pz) {
            int bx = (int) Math.floor(px);
            int by = (int) Math.floor(py);
            int bz = (int) Math.floor(pz);
            return world.get(bx, by, bz).solid || world.get(bx + 1, by, bz).solid
                    || world.get(bx - 1, by, bz).solid || world.get(bx, by, bz + 1).solid
                    || world.get(bx, by, bz - 1).solid;
        }

        private boolean collides(double px, double py, double pz) {
            double radius = 0.28;
            int minX = (int) Math.floor(px - radius);
            int maxX = (int) Math.floor(px + radius);
            int minZ = (int) Math.floor(pz - radius);
            int maxZ = (int) Math.floor(pz + radius);
            int minY = (int) Math.floor(py + 0.05);
            int maxY = (int) Math.floor(py + 1.75);
            for (int bx = minX; bx <= maxX; bx++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    for (int by = minY; by <= maxY; by++) {
                        if (world.get(bx, by, bz).solid) return true;
                    }
                }
            }
            return false;
        }

        private void editTarget(boolean place) {
            double eyeY = y + 1.62;
            Hit hit = world.raycast(x, eyeY, z, Math.sin(yaw) * Math.cos(pitch),
                    Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch), 7.0);
            if (hit == null) return;
            if (place) {
                if (hit.previous == null) return;
                Block block = hotbar[selected];
                if (!collides(hit.previous.x + 0.5, hit.previous.y, hit.previous.z + 0.5)) {
                    world.set(hit.previous.x, hit.previous.y, hit.previous.z, block);
                }
            } else {
                world.set(hit.x, hit.y, hit.z, Block.AIR);
            }
        }

        @Override public void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            new Renderer(world, x, y + 1.62, z, yaw, pitch, getWidth(), getHeight()).draw(g);
            drawHud(g);
            g.dispose();
        }

        private void drawHud(Graphics2D g) {
            int width = getWidth();
            int height = getHeight();
            int cx = width / 2;
            int cy = height / 2;
            g.setColor(new Color(255, 255, 255, 225));
            g.setStroke(new BasicStroke(2));
            g.drawLine(cx - 8, cy, cx + 8, cy);
            g.drawLine(cx, cy - 8, cx, cy + 8);

            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            g.setColor(new Color(7, 18, 30, 180));
            g.fillRoundRect(16, 16, 270, 75, 12, 12);
            g.setColor(Color.WHITE);
            g.drawString("Z E P H Y R", 30, 40);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            g.drawString("WASD move  |  SPACE jump  |  drag to look", 30, 61);
            g.drawString("Click: mine / place  |  wheel: select block", 30, 79);

            int cell = 48;
            int gap = 5;
            int total = hotbar.length * cell + (hotbar.length - 1) * gap;
            int startX = (width - total) / 2;
            int barY = height - 68;
            for (int i = 0; i < hotbar.length; i++) {
                int bx = startX + i * (cell + gap);
                g.setColor(i == selected ? new Color(245, 249, 255, 235) : new Color(12, 24, 38, 190));
                g.fillRoundRect(bx, barY, cell, cell, 8, 8);
                g.setColor(i == selected ? new Color(29, 46, 63) : new Color(220, 232, 241));
                g.setStroke(new BasicStroke(i == selected ? 3 : 1));
                g.drawRoundRect(bx, barY, cell, cell, 8, 8);
                g.setColor(hotbar[i].color);
                g.fillRect(bx + 13, barY + 10, 22, 22);
                g.setColor(i == selected ? Color.DARK_GRAY : Color.WHITE);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
                g.drawString(Integer.toString(i + 1), bx + 4, barY + 14);
            }
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            g.setColor(new Color(255, 255, 255, 210));
            g.drawString(hotbar[selected].label, startX, barY - 8);
        }

        @Override public void keyPressed(KeyEvent e) {
            int code = e.getKeyCode();
            if (code < keys.length) keys[code] = true;
            if (code >= KeyEvent.VK_1 && code <= KeyEvent.VK_6) selected = code - KeyEvent.VK_1;
            if (code == KeyEvent.VK_ESCAPE) {
                keys[KeyEvent.VK_W] = false;
                keys[KeyEvent.VK_A] = false;
                keys[KeyEvent.VK_S] = false;
                keys[KeyEvent.VK_D] = false;
                lastMouseX = -1;
                lastMouseY = -1;
            }
        }

        @Override public void keyReleased(KeyEvent e) {
            int code = e.getKeyCode();
            if (code < keys.length) keys[code] = false;
        }

        @Override public void keyTyped(KeyEvent e) { }
    }

    private static final class Renderer {
        private static final double[][][] FACES = {
                {{1, 0, 0}, {1, 1, 0}, {1, 1, 1}, {1, 0, 1}},
                {{0, 0, 1}, {0, 1, 1}, {0, 1, 0}, {0, 0, 0}},
                {{0, 1, 0}, {0, 1, 1}, {1, 1, 1}, {1, 1, 0}},
                {{0, 0, 1}, {0, 0, 0}, {1, 0, 0}, {1, 0, 1}},
                {{1, 0, 1}, {1, 1, 1}, {0, 1, 1}, {0, 0, 1}},
                {{0, 0, 0}, {0, 1, 0}, {1, 1, 0}, {1, 0, 0}}
        };
        private static final int[][] NORMALS = {
                {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
        };

        private final World world;
        private final double cameraX;
        private final double cameraY;
        private final double cameraZ;
        private final double yaw;
        private final double pitch;
        private final int width;
        private final int height;
        private final double focal;

        Renderer(World world, double cameraX, double cameraY, double cameraZ,
                 double yaw, double pitch, int width, int height) {
            this.world = world;
            this.cameraX = cameraX;
            this.cameraY = cameraY;
            this.cameraZ = cameraZ;
            this.yaw = yaw;
            this.pitch = pitch;
            this.width = width;
            this.height = height;
            this.focal = Math.min(width, height) * 0.92;
        }

        void draw(Graphics2D g) {
            g.setPaint(new GradientPaint(0, 0, new Color(82, 155, 217),
                    0, height, new Color(197, 224, 231)));
            g.fillRect(0, 0, width, height);
            List<Face> faces = new ArrayList<>();
            int minX = Math.max(0, (int) cameraX - 25);
            int maxX = Math.min(world.width - 1, (int) cameraX + 25);
            int minZ = Math.max(0, (int) cameraZ - 25);
            int maxZ = Math.min(world.depth - 1, (int) cameraZ + 25);
            for (int bx = minX; bx <= maxX; bx++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    for (int by = 0; by < world.height; by++) {
                        Block block = world.get(bx, by, bz);
                        if (!block.solid) continue;
                        double dx = bx + 0.5 - cameraX;
                        double dz = bz + 0.5 - cameraZ;
                        if (dx * dx + dz * dz > 625) continue;
                        for (int side = 0; side < FACES.length; side++) {
                            int[] normal = NORMALS[side];
                            if (world.get(bx + normal[0], by + normal[1], bz + normal[2]).solid) continue;
                            double cx = bx + 0.5;
                            double cy = by + 0.5;
                            double cz = bz + 0.5;
                            if (normal[0] * (cameraX - cx) + normal[1] * (cameraY - cy)
                                    + normal[2] * (cameraZ - cz) <= 0) continue;
                            Point2D.Double[] points = new Point2D.Double[4];
                            double depthSum = 0;
                            boolean visible = true;
                            for (int i = 0; i < 4; i++) {
                                double[] vertex = FACES[side][i];
                                Point2D.Double[] projected = project(bx + vertex[0], by + vertex[1], bz + vertex[2]);
                                if (projected == null) {
                                    visible = false;
                                    break;
                                }
                                points[i] = projected[0];
                                depthSum += projected[1].x;
                            }
                            if (visible) {
                                double light = side == 2 ? 1.0 : side == 3 ? 0.52 : 0.78;
                                faces.add(new Face(points, depthSum / 4.0, shade(block.color, light)));
                            }
                        }
                    }
                }
            }
            faces.sort(Comparator.comparingDouble((Face face) -> face.depth).reversed());
            for (Face face : faces) {
                int[] xs = new int[4];
                int[] ys = new int[4];
                for (int i = 0; i < 4; i++) {
                    xs[i] = (int) face.points[i].x;
                    ys[i] = (int) face.points[i].y;
                }
                Polygon polygon = new Polygon(xs, ys, 4);
                g.setColor(face.color);
                g.fillPolygon(polygon);
                g.setColor(new Color(22, 35, 40, 35));
                g.drawPolygon(polygon);
            }
        }

        private Point2D.Double[] project(double wx, double wy, double wz) {
            double dx = wx - cameraX;
            double dy = wy - cameraY;
            double dz = wz - cameraZ;
            double side = dx * Math.cos(yaw) - dz * Math.sin(yaw);
            double forward = dx * Math.sin(yaw) + dz * Math.cos(yaw);
            double depth = forward * Math.cos(pitch) + dy * Math.sin(pitch);
            if (depth < 0.18) return null;
            double vertical = dy * Math.cos(pitch) - forward * Math.sin(pitch);
            Point2D.Double point = new Point2D.Double(width / 2.0 + side * focal / depth,
                    height / 2.0 - vertical * focal / depth);
            return new Point2D.Double[]{point, new Point2D.Double(depth, 0)};
        }

        private static Color shade(Color color, double light) {
            return new Color((int) (color.getRed() * light), (int) (color.getGreen() * light),
                    (int) (color.getBlue() * light));
        }

        private static final class Face {
            final Point2D.Double[] points;
            final double depth;
            final Color color;

            Face(Point2D.Double[] points, double depth, Color color) {
                this.points = points;
                this.depth = depth;
                this.color = color;
            }
        }
    }

    private enum Block {
        AIR(false, new Color(0, 0, 0), "Air"),
        GRASS(true, new Color(94, 160, 77), "Grass"),
        DIRT(true, new Color(135, 91, 56), "Dirt"),
        STONE(true, new Color(126, 132, 135), "Stone"),
        SAND(true, new Color(214, 196, 133), "Sand"),
        WOOD(true, new Color(132, 95, 57), "Wood"),
        LEAVES(true, new Color(71, 132, 72), "Leaves");

        final boolean solid;
        final Color color;
        final String label;

        Block(boolean solid, Color color, String label) {
            this.solid = solid;
            this.color = color;
            this.label = label;
        }
    }

    private static final class World {
        final int width;
        final int height;
        final int depth;
        private final Block[][][] blocks;
        private final int[][] heights;

        World(int width, int height, int depth, long seed) {
            this.width = width;
            this.height = height;
            this.depth = depth;
            blocks = new Block[width][height][depth];
            heights = new int[width][depth];
            for (int bx = 0; bx < width; bx++) {
                for (int bz = 0; bz < depth; bz++) {
                    int surface = 4 + (int) Math.round(
                            Math.sin((bx + seed % 19) * 0.21) * 1.35
                                    + Math.cos((bz - seed % 13) * 0.18) * 1.5
                                    + Math.sin((bx + bz) * 0.12) * 0.8);
                    surface = Math.max(2, Math.min(height - 6, surface));
                    heights[bx][bz] = surface;
                    for (int by = 0; by <= surface; by++) {
                        Block material = by == surface ? Block.GRASS
                                : by >= surface - 3 ? Block.DIRT : Block.STONE;
                        blocks[bx][by][bz] = material;
                    }
                }
            }
            addTrees(seed);
        }

        private void addTrees(long seed) {
            for (int bx = 4; bx < width - 4; bx += 9) {
                for (int bz = 4; bz < depth - 4; bz += 10) {
                    if (Math.floorMod(bx * 31 + bz * 17 + (int) seed, 4) != 0) continue;
                    int base = heights[bx][bz] + 1;
                    for (int dy = 0; dy < 3; dy++) set(bx, base + dy, bz, Block.WOOD);
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            for (int dy = 2; dy <= 4; dy++) {
                                if (Math.abs(dx) + Math.abs(dz) + Math.max(0, dy - 3) <= 3
                                        && get(bx + dx, base + dy, bz + dz) == Block.AIR) {
                                    set(bx + dx, base + dy, bz + dz, Block.LEAVES);
                                }
                            }
                        }
                    }
                }
            }
        }

        int heightAt(int bx, int bz) {
            if (bx < 0 || bz < 0 || bx >= width || bz >= depth) return 0;
            return heights[bx][bz];
        }

        Block get(int bx, int by, int bz) {
            if (bx < 0 || by < 0 || bz < 0 || bx >= width || by >= height || bz >= depth) {
                return Block.AIR;
            }
            Block block = blocks[bx][by][bz];
            return block == null ? Block.AIR : block;
        }

        void set(int bx, int by, int bz, Block block) {
            if (bx < 0 || by < 0 || bz < 0 || bx >= width || by >= height || bz >= depth) return;
            blocks[bx][by][bz] = block;
        }

        Hit raycast(double ox, double oy, double oz, double dx, double dy, double dz, double maxDistance) {
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (length == 0) return null;
            dx /= length;
            dy /= length;
            dz /= length;
            int previousX = (int) Math.floor(ox);
            int previousY = (int) Math.floor(oy);
            int previousZ = (int) Math.floor(oz);
            for (double distance = 0; distance <= maxDistance; distance += 0.04) {
                double rx = ox + dx * distance;
                double ry = oy + dy * distance;
                double rz = oz + dz * distance;
                int bx = (int) Math.floor(rx);
                int by = (int) Math.floor(ry);
                int bz = (int) Math.floor(rz);
                if (get(bx, by, bz).solid) {
                    return new Hit(bx, by, bz, get(bx, by, bz),
                            new Cell(previousX, previousY, previousZ));
                }
                previousX = bx;
                previousY = by;
                previousZ = bz;
            }
            return null;
        }
    }

    private static final class Hit {
        final int x;
        final int y;
        final int z;
        final Block block;
        final Cell previous;

        Hit(int x, int y, int z, Block block, Cell previous) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.block = block;
            this.previous = previous;
        }
    }

    private static final class Cell {
        final int x;
        final int y;
        final int z;

        Cell(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
