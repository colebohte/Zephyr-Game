package zephyr;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.Comparator;

public final class Zephyr {
    private Zephyr() { }

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--self-test")) {
            runSelfTests();
            return;
        }

        ConnectionOptions options;
        try {
            options = parseArguments(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println("Usage: Zephyr [--connect <host[:port]|classicube://host[:port]>]"
                    + " [--username <name>] [--mppass <key>]");
            return;
        }
        SwingUtilities.invokeLater(() -> new GameWindow(options));
    }

    private static ConnectionOptions parseArguments(String[] args) {
        String address = null;
        String username = System.getProperty("user.name", "Player");
        String mppass = "";
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--connect" -> {
                    if (++i >= args.length) throw new IllegalArgumentException("--connect requires a server address");
                    address = args[i];
                }
                case "--username" -> {
                    if (++i >= args.length) throw new IllegalArgumentException("--username requires a name");
                    username = args[i];
                }
                case "--mppass" -> {
                    if (++i >= args.length) throw new IllegalArgumentException("--mppass requires a key");
                    mppass = args[i];
                }
                case "--help", "-h" -> {
                    throw new IllegalArgumentException("Usage: Zephyr [--connect <host[:port]|classicube://host[:port]>]"
                            + " [--username <name>] [--mppass <key>]");
                }
                default -> throw new IllegalArgumentException("Unknown option: " + args[i]);
            }
        }
        if (address == null) return null;
        ClassicClient.parseAddress(address);
        if (username.isBlank()) throw new IllegalArgumentException("Username cannot be empty");
        return new ConnectionOptions(address, username, mppass);
    }

    private record ConnectionOptions(String address, String username, String mppass) { }
    private record HackControl(
            boolean canFly, boolean canNoclip, boolean canSpeed, int jumpHeight) { }
    private record EnvironmentColorState(int variable, int red, int green, int blue, boolean reset) { }
    private record SelectionState(
            int id, String label, int x1, int y1, int z1, int x2, int y2, int z2,
            int red, int green, int blue, int alpha) { }
    private record HotbarUpdate(int slot, int blockId) { }
    private record HeldBlockState(int blockId, boolean canChange) { }
    private record TextColorState(int code, int red, int green, int blue, int alpha) { }
    private record EntitySpawnState(
            int id, String name, int x, int y, int z, int yaw, int pitch) { }
    private record EntityMoveState(
            int id, int x, int y, int z, int yaw, int pitch, boolean relative) { }
    private record BlockDefinitionState(
            int id, String name, int collideType, int topTexture, int sideTexture,
            int bottomTexture, boolean blocksLight, int shape, int drawType) { }
    private record PlayerListEntry(int id, String name, String listName, String groupName, int groupRank) {
        String displayName() {
            return listName.isBlank() ? name : listName;
        }
    }

    private static void runSelfTests() {
        World world = new World(32, 24, 32, 8128L);
        check(world.get(16, 0, 16) != Block.AIR, "generated terrain has a solid base");
        boolean hasWater = false;
        boolean hasSnow = false;
        boolean hasOre = false;
        boolean hasCave = false;
        for (int bx = 0; bx < world.width; bx++) {
            for (int by = 0; by < world.height; by++) {
                for (int bz = 0; bz < world.depth; bz++) {
                    hasWater |= world.get(bx, by, bz) == Block.WATER;
                    hasSnow |= world.get(bx, by, bz) == Block.SNOW;
                    hasOre |= world.get(bx, by, bz).ore;
                    hasCave |= by > 1 && world.get(bx, by, bz) == Block.AIR
                            && world.get(bx, by + 1, bz).solid;
                }
            }
        }
        check(hasWater && hasSnow, "generated world includes lakes and snowy hills");
        check(hasOre && hasCave, "generated world includes underground caves and ore");
        world.set(3, 20, 3, Block.STONE);
        check(world.get(3, 20, 3) == Block.STONE, "blocks can be placed");
        world.set(4, 20, 3, Block.CRYSTAL_ORE);
        check(world.get(4, 20, 3).ore, "ore blocks can be placed");
        Block serverBlock = Block.fromClassicId(200);
        world.set(5, 20, 3, serverBlock);
        check(serverBlock.classicId() == 200 && serverBlock != Block.STONE
                        && serverBlock.texture(0).getRGB(0, 0) != serverBlock.texture(0).getRGB(1, 0),
                "unknown server block IDs retain identity and receive generated textures");
        World customBlockMap = World.fromClassicMap(1, 1, 1, new byte[]{(byte) 200});
        check(customBlockMap.get(0, 0, 0).classicId() == 200,
                "Classic map loading preserves unknown block IDs");
        check(world.get(-1, 5, 3) == Block.AIR, "out-of-bounds blocks are air");
        check(world.raycast(1.5, 20.5, 3.5, 1, 0, 0, 5).block == Block.STONE,
                "raycast selects a block");
        check(world.raycast(1.5, 20.5, 3.5, 0, 1, 0, 5) == null,
                "raycast misses empty space");
        check(ClassicClient.buildLogin("Cole", "key").length == 131,
                "Classic login packet has protocol 7 framing");
        check(ClassicClient.buildLogin("Cole", "key")[130] == 0x42,
                "Classic login advertises CPE support");
        check(ClassicClient.buildCpeExtInfo("Zephyr", 0).length == 67,
                "CPE extension info packet has fixed framing");
        check(ClassicClient.buildCpeExtEntry("ExtPlayerList", 2).length == 69,
                "CPE extension entries have fixed framing");
        check(ClassicClient.parseAddress("classicube://example.org:25566").port() == 25566,
                "server URLs parse their explicit port");
        check(ClassicClient.packetSize(0x03) == 1028, "Classic map chunks use the fixed packet size");
        check(ClassicClient.packetSize(0x28) == 65, "map URL packets use the unextended CPE size");
        check(ClassicClient.packetSize(0x18) == 3, "ExtPlayerList removal uses a 16-bit player ID");
        check(ClassicClient.packetSize(0x1F) == 2, "weather packets have a one-byte weather value");
        check(ClassicClient.packetSize(0x20) == 8, "HackControl packets include permissions and jump height");
        check(ClassicClient.packetSize(0x1C) == 4, "BlockPermissions packets include both action flags");
        check(ClassicClient.packetSize(0x1A) == 86 && ClassicClient.packetSize(0x1B) == 2,
                "selection cuboid create and remove packets have fixed sizes");
        check(ClassicClient.packetSize(0x14) == 3 && ClassicClient.packetSize(0x2D) == 3,
                "held-block and hotbar packets have fixed sizes");
        check(ClassicClient.packetSize(0x2B) == 4, "two-way ping packets carry a 16-bit identifier");
        check(ClassicClient.packetSize(0x27) == 6, "TextColors packets carry RGBA and a format code");
        check(ClassicClient.packetSize(0x22) == 15, "PlayerClick packets carry target and block-face data");
        check(ClassicClient.packetSize(0x23) == 80 && ClassicClient.packetSize(0x24) == 2,
                "BlockDefinitions create and remove packets use their protocol sizes");
        check(ClassicClient.packetSize(0x36) == 11,
                "ExtEntityTeleport packets have their base CPE framing size");
        byte[] classicChat = ClassicClient.buildChatPackets("hello", false)[0];
        check((classicChat[1] & 0xFF) == 0xFF,
                "Classic chat identifies the client as entity 255");
        check(ClassicClient.buildChatPackets("x".repeat(70), true).length == 2,
                "LongerMessages splits chat into 64-byte chunks");
        check(ClassicClient.packetSize(0x1A) == 86 && ClassicClient.packetSize(0x1B) == 2,
                "selection cuboid create and remove packets have fixed sizes");
        testClassicServerConnection();
        BufferedImage frame = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            new Renderer(world, 16.5, 12.0, 16.5, 0.6, -0.12, 0.25, 0, new Color[8],
                    List.of(new PlayerState(7, "TestPlayer", 16.5, 12.0, 20.0, 0, 0)),
                    List.of(), 800, 600).draw(graphics);
        } finally {
            graphics.dispose();
        }
        BufferedImage emptyFrame = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB);
        Graphics2D emptyGraphics = emptyFrame.createGraphics();
        try {
            new Renderer(world, 16.5, 12.0, 16.5, 0.6, -0.12, 0.25, 0, new Color[8],
                    List.of(), List.of(), 800, 600).draw(emptyGraphics);
        } finally {
            emptyGraphics.dispose();
        }
        int avatarPixels = 0;
        for (int py = 0; py < frame.getHeight(); py++) {
            for (int px = 0; px < frame.getWidth(); px++) {
                if (frame.getRGB(px, py) != emptyFrame.getRGB(px, py)) avatarPixels++;
            }
        }
        check(avatarPixels > 20, "world renderer draws remote player avatars");
        int terrainPixels = 0;
        for (int py = 0; py < frame.getHeight(); py++) {
            for (int px = 0; px < frame.getWidth(); px++) {
                Color pixel = new Color(frame.getRGB(px, py), true);
                if (pixel.getGreen() > pixel.getRed() * 1.2
                        && pixel.getGreen() > pixel.getBlue() * 1.2) terrainPixels++;
            }
        }
        check(terrainPixels > 500, "world renderer draws terrain");
        Path saveFile;
        try {
            saveFile = Files.createTempFile("zephyr-self-test-", ".zph");
            try {
                world.save(saveFile, 2.5, 10.0, 4.5, 1.25, -0.3, true, 0.4, 12, true);
                GameSave saved = GameSave.load(saveFile);
                check(saved.world.get(3, 20, 3) == Block.STONE, "saved worlds keep placed blocks");
                check(saved.world.get(4, 20, 3) == Block.CRYSTAL_ORE,
                        "saved worlds keep new ore blocks");
                check(saved.world.get(5, 20, 3).classicId() == 200,
                        "saved worlds keep server-defined block IDs");
                check(saved.x == 2.5 && saved.z == 4.5 && saved.creative,
                        "saved worlds keep player state");
                check(saved.selected == 12 && saved.timeOfDay == 0.4 && saved.dayCycle,
                        "saved worlds keep gameplay settings");
            } finally {
                Files.deleteIfExists(saveFile);
            }
        } catch (IOException e) {
            throw new AssertionError("World save/load test failed", e);
        }
        System.out.println("Zephyr self-tests passed.");
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError("Failed: " + description);
    }

    private static void testClassicServerConnection() {
        CompletableFuture<byte[]> loadedMap = new CompletableFuture<>();
        CompletableFuture<PlayerListEntry> listedPlayer = new CompletableFuture<>();
        CompletableFuture<Integer> removedPlayer = new CompletableFuture<>();
        CompletableFuture<Integer> weatherType = new CompletableFuture<>();
        CompletableFuture<EnvironmentColorState> environmentColor = new CompletableFuture<>();
        CompletableFuture<EnvironmentColorState> resetEnvironmentColor = new CompletableFuture<>();
        CompletableFuture<SelectionState> selection = new CompletableFuture<>();
        CompletableFuture<Integer> removedSelection = new CompletableFuture<>();
        CompletableFuture<HotbarUpdate> hotbarUpdate = new CompletableFuture<>();
        CompletableFuture<HeldBlockState> heldBlock = new CompletableFuture<>();
        CompletableFuture<TextColorState> textColor = new CompletableFuture<>();
        CompletableFuture<HackControl> hackControl = new CompletableFuture<>();
        CompletableFuture<boolean[]> blockPermissions = new CompletableFuture<>();
        CompletableFuture<EntitySpawnState> extendedSpawn = new CompletableFuture<>();
        CompletableFuture<EntityMoveState> extendedMove = new CompletableFuture<>();
        CompletableFuture<EntityMoveState> extendedTeleport = new CompletableFuture<>();
        CompletableFuture<BlockDefinitionState> definedBlock = new CompletableFuture<>();
        CompletableFuture<Integer> undefinedBlock = new CompletableFuture<>();
        AtomicReference<Throwable> serverFailure = new AtomicReference<>();
        try (ServerSocket server = new ServerSocket(0)) {
            Thread mockServer = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    DataInputStream in = new DataInputStream(socket.getInputStream());
                    DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                    byte[] login = new byte[131];
                    in.readFully(login);
                    if (login[0] != 0 || login[1] != ClassicClient.PROTOCOL_VERSION) {
                        throw new IOException("Client sent an invalid login packet");
                    }
                    byte[] identification = new byte[131];
                    identification[0] = 0;
                    identification[1] = ClassicClient.PROTOCOL_VERSION;
                    writeTestString(identification, 2, "Test server");
                    writeTestString(identification, 66, "Loopback test");
                    out.write(identification);
                    out.write(ClassicClient.buildCpeExtInfo("Test server", 8));
                    out.write(ClassicClient.buildCpeExtEntry("ExtPlayerList", 2));
                    out.write(ClassicClient.buildCpeExtEntry("TwoWayPing", 1));
                    out.write(ClassicClient.buildCpeExtEntry("LongerMessages", 1));
                    out.write(ClassicClient.buildCpeExtEntry("PlayerClick", 1));
                    out.write(ClassicClient.buildCpeExtEntry("ExtEntityPositions", 1));
                    out.write(ClassicClient.buildCpeExtEntry("ExtEntityTeleport", 1));
                    out.write(ClassicClient.buildCpeExtEntry("HeldBlock", 1));
                    out.write(ClassicClient.buildCpeExtEntry("BlockDefinitions", 1));
                    out.flush();

                    byte[] extensionInfo = ClassicClient.readPacket(in);
                    if ((extensionInfo[0] & 0xFF) != 0x10
                            || extensionInfo[65] != 0 || extensionInfo[66] != 15) {
                        throw new IOException("Client advertised an incorrect CPE extension count");
                    }
                    String[] expectedExtensions = {
                        "ExtPlayerList", "EnvWeatherType", "HackControl", "BlockPermissions",
                        "EnvColors", "SelectionCuboid", "HeldBlock", "SetHotbar",
                        "TwoWayPing", "LongerMessages", "TextColors", "PlayerClick",
                        "ExtEntityPositions", "ExtEntityTeleport", "BlockDefinitions"
                    };
                    int[] expectedVersions = {2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1};
                    for (int i = 0; i < expectedExtensions.length; i++) {
                        byte[] extensionEntry = ClassicClient.readPacket(in);
                        int version = (extensionEntry[65] & 0xFF) << 24
                                | (extensionEntry[66] & 0xFF) << 16
                                | (extensionEntry[67] & 0xFF) << 8
                                | extensionEntry[68] & 0xFF;
                        if ((extensionEntry[0] & 0xFF) != 0x11
                                || !readTestString(extensionEntry, 1, 64).equals(expectedExtensions[i])
                                || version != expectedVersions[i]) {
                            throw new IOException("Client advertised an unexpected CPE extension");
                        }
                    }

                    out.write(new byte[]{0x2B, 1, 0x12, 0x34});
                    out.flush();
                    byte[] pingReply = ClassicClient.readPacket(in);
                    if ((pingReply[0] & 0xFF) != 0x2B || pingReply[1] != 1
                            || pingReply[2] != 0x12 || pingReply[3] != 0x34) {
                        throw new IOException("Client did not answer the CPE two-way ping");
                    }

                    byte[] defineBlockPacket = new byte[80];
                    defineBlockPacket[0] = 0x23;
                    defineBlockPacket[1] = (byte) 200;
                    writeTestString(defineBlockPacket, 2, "Emerald Block");
                    defineBlockPacket[66] = 2;
                    defineBlockPacket[67] = (byte) 128;
                    defineBlockPacket[68] = 11;
                    defineBlockPacket[69] = 22;
                    defineBlockPacket[70] = 33;
                    defineBlockPacket[71] = 0;
                    defineBlockPacket[74] = 16;
                    defineBlockPacket[75] = 1;
                    out.write(defineBlockPacket);
                    out.write(new byte[]{0x24, (byte) 201});

                    byte[] extendedSpawnPacket = new byte[80];
                    extendedSpawnPacket[0] = 0x07;
                    extendedSpawnPacket[1] = 7;
                    writeTestString(extendedSpawnPacket, 2, "Extended");
                    writeTestI32(extendedSpawnPacket, 66, 70_000);
                    writeTestI32(extendedSpawnPacket, 70, 80_000);
                    writeTestI32(extendedSpawnPacket, 74, 90_000);
                    extendedSpawnPacket[78] = 64;
                    extendedSpawnPacket[79] = 32;
                    out.write(extendedSpawnPacket);
                    byte[] extendedMovePacket = new byte[16];
                    extendedMovePacket[0] = 0x08;
                    extendedMovePacket[1] = 7;
                    writeTestI32(extendedMovePacket, 2, 100_000);
                    writeTestI32(extendedMovePacket, 6, 120_000);
                    writeTestI32(extendedMovePacket, 10, 140_000);
                    extendedMovePacket[14] = 96;
                    extendedMovePacket[15] = 48;
                    out.write(extendedMovePacket);
                    byte[] extendedTeleportPacket = new byte[17];
                    extendedTeleportPacket[0] = 0x36;
                    extendedTeleportPacket[1] = 7;
                    extendedTeleportPacket[2] = 0x15;
                    writeTestI32(extendedTeleportPacket, 3, 160_000);
                    writeTestI32(extendedTeleportPacket, 7, 180_000);
                    writeTestI32(extendedTeleportPacket, 11, 200_000);
                    extendedTeleportPacket[15] = (byte) 128;
                    extendedTeleportPacket[16] = 64;
                    out.write(extendedTeleportPacket);

                    out.write(new byte[]{0x1F, 2});
                    out.write(new byte[]{0x20, 1, 1, 1, 0, 1, 0, 64});
                    out.write(new byte[]{0x1C, 1, 0, 1});
                    out.write(new byte[]{0x19, 0, 0, (byte) 128, 0, (byte) 200, 0, (byte) 255});
                    out.write(new byte[]{0x19, 0, 1, 0, 0, 0, 0, 0});
                    out.write(new byte[]{0x2D, 20, 0});
                    out.write(new byte[]{0x14, 20, 0});
                    out.write(new byte[]{0x27, (byte) 240, 40, 20, (byte) 255, 'z'});
                    byte[] selectionPacket = new byte[86];
                    selectionPacket[0] = 0x1A;
                    selectionPacket[1] = 5;
                    writeTestString(selectionPacket, 2, "Protected area");
                    writeTestU16(selectionPacket, 66, -4);
                    writeTestU16(selectionPacket, 68, 5);
                    writeTestU16(selectionPacket, 70, 6);
                    writeTestU16(selectionPacket, 72, 7);
                    writeTestU16(selectionPacket, 74, 8);
                    writeTestU16(selectionPacket, 76, 9);
                    selectionPacket[79] = (byte) 240;
                    selectionPacket[81] = (byte) 128;
                    selectionPacket[83] = 64;
                    selectionPacket[85] = (byte) 200;
                    out.write(selectionPacket);
                    out.write(new byte[]{0x1B, 5});
                    byte[] player = new byte[196];
                    player[0] = 0x16;
                    player[2] = 42;
                    writeTestString(player, 3, "Player42");
                    writeTestString(player, 67, "Builder");
                    writeTestString(player, 131, "Architects");
                    player[195] = 7;
                    out.write(player);
                    out.write(new byte[]{0x18, 0, 42});

                    byte[] rawBlocks = {0, 1, 2, 3, 4, 5, 6, 7};
                    ByteArrayOutputStream compressedBytes = new ByteArrayOutputStream();
                    try (DataOutputStream compressed = new DataOutputStream(
                            new java.util.zip.GZIPOutputStream(compressedBytes))) {
                        compressed.writeInt(rawBlocks.length);
                        compressed.write(rawBlocks);
                    }
                    byte[] compressedMap = compressedBytes.toByteArray();
                    byte[] levelBegin = {2};
                    out.write(levelBegin);
                    byte[] chunk = new byte[1028];
                    chunk[0] = 3;
                    chunk[1] = (byte) (compressedMap.length >>> 8);
                    chunk[2] = (byte) compressedMap.length;
                    System.arraycopy(compressedMap, 0, chunk, 3, compressedMap.length);
                    out.write(chunk);
                    out.write(new byte[]{4, 0, 2, 0, 2, 0, 2});
                    out.flush();

                    byte[] firstChat = ClassicClient.readPacket(in);
                    byte[] finalChat = ClassicClient.readPacket(in);
                    if ((firstChat[0] & 0xFF) != 0x0D || firstChat[1] != 1
                            || !readTestString(firstChat, 2, 64).equals("x".repeat(64))
                            || (finalChat[0] & 0xFF) != 0x0D || finalChat[1] != 0
                            || !readTestString(finalChat, 2, 64).equals("x".repeat(6))) {
                        throw new IOException("LongerMessages chat packets were incorrectly framed");
                    }

                    byte[] clickPress = ClassicClient.readPacket(in);
                    byte[] clickRelease = ClassicClient.readPacket(in);
                    if ((clickPress[0] & 0xFF) != 0x22 || clickPress[1] != 1 || clickPress[2] != 0
                            || readTestU16(clickPress, 3) != 16384 || readTestU16(clickPress, 5) != 8192
                            || clickPress[7] != (byte) 255 || readTestU16(clickPress, 8) != 1
                            || readTestU16(clickPress, 10) != 2 || readTestU16(clickPress, 12) != 3
                            || clickPress[14] != 4 || (clickRelease[0] & 0xFF) != 0x22
                            || clickRelease[1] != 1 || clickRelease[2] != 1) {
                        throw new IOException("PlayerClick press/release packets were incorrectly encoded");
                    }
                    byte[] position = new byte[16];
                    in.readFully(position);
                    if ((position[0] & 0xFF) != 0x08 || position[1] != 10
                            || readTestI32(position, 2) != 96_000
                            || readTestI32(position, 6) != 128_051
                            || readTestI32(position, 10) != 160_000
                            || (position[14] & 0xFF) != 64 || (position[15] & 0xFF) != 32) {
                        throw new IOException("Extended player position was incorrectly encoded");
                    }
                } catch (Throwable e) {
                    serverFailure.set(e);
                    loadedMap.completeExceptionally(e);
                }
            }, "Zephyr-Protocol-Self-Test");
            mockServer.setDaemon(true);
            mockServer.start();
            ClassicClient client = ClassicClient.connect("127.0.0.1:" + server.getLocalPort(),
                    "Tester", "", new ClassicClient.Listener() {
                        @Override public void onStatus(String status) { }
                        @Override public void onServerInfo(String name, String motd, int userType) { }
                        @Override public void onWorldLoaded(
                                int width, int height, int depth, byte[] blocks) {
                            if (width != 2 || height != 2 || depth != 2) {
                                loadedMap.completeExceptionally(new AssertionError("Wrong map dimensions"));
                            } else {
                                loadedMap.complete(blocks);
                            }
                        }
                        @Override public void onBlockChanged(int x, int y, int z, int block) { }
                        @Override public void onChat(int playerId, String message) { }
                        @Override public void onEntityAdded(
                                int id, String name, int x, int y, int z, int yaw, int pitch) {
                            extendedSpawn.complete(
                                    new EntitySpawnState(id, name, x, y, z, yaw, pitch));
                        }
                        @Override public void onPlayerListEntry(
                                int id, String name, String listName, String groupName, int groupRank) {
                            listedPlayer.complete(new PlayerListEntry(
                                    id, name, listName, groupName, groupRank));
                        }
                        @Override public void onPlayerListRemoved(int id) {
                            removedPlayer.complete(id);
                        }
                        @Override public void onWeatherChanged(int weather) {
                            weatherType.complete(weather);
                        }
                        @Override public void onEnvironmentColor(
                                int variable, int red, int green, int blue, boolean reset) {
                            EnvironmentColorState state =
                                    new EnvironmentColorState(variable, red, green, blue, reset);
                            (reset ? resetEnvironmentColor : environmentColor).complete(state);
                        }
                        @Override public void onSelectionAdded(ClassicClient.Selection value) {
                            selection.complete(new SelectionState(value.id(), value.label(),
                                    value.x1(), value.y1(), value.z1(), value.x2(), value.y2(), value.z2(),
                                    value.red(), value.green(), value.blue(), value.alpha()));
                        }
                        @Override public void onSelectionRemoved(int id) {
                            removedSelection.complete(id);
                        }
                        @Override public void onHeldBlock(int blockId, boolean canChange) {
                            heldBlock.complete(new HeldBlockState(blockId, canChange));
                        }
                        @Override public void onHotbarSlot(int slot, int blockId) {
                            hotbarUpdate.complete(new HotbarUpdate(slot, blockId));
                        }
                        @Override public void onTextColor(
                                int code, int red, int green, int blue, int alpha) {
                            textColor.complete(new TextColorState(code, red, green, blue, alpha));
                        }
                        @Override public void onHackControl(
                                boolean canFly, boolean canNoclip, boolean canSpeed,
                                boolean canRespawn, boolean canUseThirdPerson, int jumpHeight) {
                            hackControl.complete(new HackControl(
                                    canFly, canNoclip, canSpeed, jumpHeight));
                        }
                        @Override public void onBlockPermissions(
                                int blockId, boolean canPlace, boolean canDelete) {
                            if (blockId == 1) blockPermissions.complete(new boolean[]{canPlace, canDelete});
                        }
                        @Override public void onBlockDefined(
                                int id, String name, int collideType, int topTexture, int sideTexture,
                                int bottomTexture, boolean blocksLight, int shape, int drawType) {
                            Block.fromClassicId(id).applyServerDefinition(name, collideType,
                                    topTexture, sideTexture, bottomTexture, blocksLight, shape, drawType);
                            definedBlock.complete(new BlockDefinitionState(id, name, collideType,
                                    topTexture, sideTexture, bottomTexture, blocksLight, shape, drawType));
                        }
                        @Override public void onBlockUndefined(int id) {
                            Block.fromClassicId(id).resetServerDefinition();
                            undefinedBlock.complete(id);
                        }
                        @Override public void onEntityMoved(int id, int x, int y, int z, int yaw, int pitch,
                                                            boolean relative, boolean hasPosition,
                                                            boolean hasOrientation) {
                            if (hasPosition && !relative) {
                                extendedMove.complete(
                                        new EntityMoveState(id, x, y, z, yaw, pitch, false));
                            } else if (hasPosition && relative) {
                                extendedTeleport.complete(
                                        new EntityMoveState(id, x, y, z, yaw, pitch, true));
                            }
                        }
                        @Override public void onEntityRemoved(int id) { }
                        @Override public void onDisconnected(String reason) {
                            if (!loadedMap.isDone()) {
                                loadedMap.completeExceptionally(new IOException(reason));
                            }
                        }
                    });
            try {
                byte[] map = loadedMap.get(5, TimeUnit.SECONDS);
                check(map.length == 8 && map[0] == 0 && map[7] == 7,
                        "Classic connection negotiates CPE and decompresses a server map");
                EntitySpawnState spawn = extendedSpawn.get(5, TimeUnit.SECONDS);
                check(spawn.id == 7 && spawn.name.equals("Extended")
                                && spawn.x == 70_000 && spawn.y == 80_000 && spawn.z == 90_000
                                && spawn.yaw == 64 && spawn.pitch == 32,
                        "ExtEntityPositions decodes 32-bit entity spawn coordinates");
                EntityMoveState move = extendedMove.get(5, TimeUnit.SECONDS);
                check(move.id == 7 && move.x == 100_000 && move.y == 120_000
                                && move.z == 140_000 && move.yaw == 96 && move.pitch == 48,
                        "ExtEntityPositions decodes 32-bit entity teleport coordinates");
                EntityMoveState teleport = extendedTeleport.get(5, TimeUnit.SECONDS);
                check(teleport.id == 7 && teleport.relative
                                && teleport.x == 160_000 && teleport.y == 180_000
                                && teleport.z == 200_000 && teleport.yaw == 128 && teleport.pitch == 64,
                        "ExtEntityTeleport decodes relative movement flags and extended coordinates");
                client.sendChat("x".repeat(70));
                client.sendPlayerClick(1, true, Math.PI / 2, Math.PI / 4,
                        255, 1, 2, 3, 4);
                client.sendPlayerClick(1, false, Math.PI / 2, Math.PI / 4,
                        255, 1, 2, 3, 4);
                client.sendPosition(3_000, 4_000, 5_000, 90, 45, 10);
                PlayerListEntry player = listedPlayer.get(5, TimeUnit.SECONDS);
                check(player.id == 42 && player.name.equals("Player42")
                                && player.listName.equals("Builder")
                                && player.groupName.equals("Architects") && player.groupRank == 7,
                        "ExtPlayerList entries decode their names and group metadata");
                check(removedPlayer.get(5, TimeUnit.SECONDS) == 42,
                        "ExtPlayerList removal decodes its 16-bit player ID");
                check(weatherType.get(5, TimeUnit.SECONDS) == 2,
                        "EnvWeatherType decodes snowy weather");
                EnvironmentColorState color = environmentColor.get(5, TimeUnit.SECONDS);
                check(color.variable == 0 && color.red == 128 && color.green == 200
                                && color.blue == 255 && !color.reset,
                        "EnvColors decodes the sky color from 16-bit channel fields");
                check(resetEnvironmentColor.get(5, TimeUnit.SECONDS).reset,
                        "EnvColors resets a channel containing an out-of-range value");
                SelectionState cuboid = selection.get(5, TimeUnit.SECONDS);
                check(cuboid.id == 5 && cuboid.label.equals("Protected area")
                                && cuboid.x1 == -4 && cuboid.y1 == 5 && cuboid.z1 == 6
                                && cuboid.x2 == 7 && cuboid.y2 == 8 && cuboid.z2 == 9
                                && cuboid.red == 240 && cuboid.green == 128
                                && cuboid.blue == 64 && cuboid.alpha == 200,
                        "SelectionCuboid decodes signed bounds and RGBA");
                check(removedSelection.get(5, TimeUnit.SECONDS) == 5,
                        "SelectionCuboid removal decodes its selection ID");
                HotbarUpdate hotbar = hotbarUpdate.get(5, TimeUnit.SECONDS);
                check(hotbar.slot == 0 && hotbar.blockId == 20,
                        "SetHotbar decodes the server-assigned slot and block");
                HeldBlockState held = heldBlock.get(5, TimeUnit.SECONDS);
                check(held.blockId == 20 && !held.canChange,
                        "HeldBlock applies the server-held block lock");
                TextColorState colorCode = textColor.get(5, TimeUnit.SECONDS);
                check(colorCode.code == 'z' && colorCode.red == 240
                                && colorCode.green == 40 && colorCode.blue == 20
                                && colorCode.alpha == 255,
                        "TextColors decodes the custom chat color definition");
                HackControl control = hackControl.get(5, TimeUnit.SECONDS);
                check(control.canFly && control.canNoclip && control.canSpeed
                                && control.jumpHeight == 64,
                        "HackControl decodes flight, noclip, speed, and jump-height permissions");
                boolean[] permissions = blockPermissions.get(5, TimeUnit.SECONDS);
                check(!permissions[0] && permissions[1],
                        "BlockPermissions decodes placement and deletion independently");
                BlockDefinitionState definition = definedBlock.get(5, TimeUnit.SECONDS);
                Block customBlock = Block.fromClassicId(definition.id);
                check(definition.name.equals("Emerald Block") && definition.collideType == 2
                                && definition.topTexture == 11 && definition.sideTexture == 22
                                && definition.bottomTexture == 33 && definition.blocksLight
                                && definition.shape == 16 && definition.drawType == 1
                                && customBlock.label.equals("Emerald Block") && customBlock.solid
                                && customBlock.opaque,
                        "BlockDefinitions applies server block properties and texture IDs");
                check(undefinedBlock.get(5, TimeUnit.SECONDS) == 201
                                && Block.fromClassicId(201).label.equals("Block 201"),
                        "BlockDefinitions undefines a custom block back to its fallback");
                if (serverFailure.get() != null) {
                    throw new AssertionError("Mock Classic server failed", serverFailure.get());
                }
            } finally {
                client.close();
                mockServer.join(2_000);
            }
        } catch (Exception e) {
            throw new AssertionError("Classic protocol loopback test failed", e);
        }
    }

    private static void writeTestString(byte[] packet, int offset, String value) {
        byte[] text = value.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        java.util.Arrays.fill(packet, offset, offset + 64, (byte) ' ');
        System.arraycopy(text, 0, packet, offset, text.length);
    }

    private static void writeTestU16(byte[] packet, int offset, int value) {
        packet[offset] = (byte) (value >>> 8);
        packet[offset + 1] = (byte) value;
    }

    private static void writeTestI32(byte[] packet, int offset, int value) {
        packet[offset] = (byte) (value >>> 24);
        packet[offset + 1] = (byte) (value >>> 16);
        packet[offset + 2] = (byte) (value >>> 8);
        packet[offset + 3] = (byte) value;
    }

    private static int readTestU16(byte[] packet, int offset) {
        return (packet[offset] & 0xFF) << 8 | packet[offset + 1] & 0xFF;
    }

    private static int readTestI32(byte[] packet, int offset) {
        return (packet[offset] & 0xFF) << 24 | (packet[offset + 1] & 0xFF) << 16
                | (packet[offset + 2] & 0xFF) << 8 | packet[offset + 3] & 0xFF;
    }

    private static String readTestString(byte[] packet, int offset, int length) {
        int end = offset + length;
        while (end > offset && packet[end - 1] == ' ') end--;
        return new String(packet, offset, end - offset,
                java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    private static Map<Character, Color> classicChatColors() {
        String codes = "0123456789abcdef";
        int[] rgb = {
            0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
            0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
        };
        Map<Character, Color> colors = new HashMap<>();
        for (int i = 0; i < codes.length(); i++) colors.put(codes.charAt(i), new Color(rgb[i]));
        return colors;
    }

    private static final class GameWindow {
        private final JFrame frame = new JFrame("Zephyr");
        private final GamePanel panel;

        GameWindow(ConnectionOptions options) {
            panel = new GamePanel(options);
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setContentPane(panel);
            frame.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override public void windowClosing(java.awt.event.WindowEvent e) {
                    panel.saveWorld();
                    panel.closeNetwork();
                }
            });
            frame.pack();
            frame.setMinimumSize(new Dimension(720, 480));
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            panel.requestFocusInWindow();
        }
    }

    private static final class GamePanel extends JPanel implements KeyListener {
        private static final Path SAVE_FILE = Path.of(
                System.getProperty("user.home"), ".zephyr", "worlds", "meadow.zph");
        private World world;
        private final boolean[] keys = new boolean[512];
        private final boolean[] canPlaceBlock = new boolean[256];
        private final boolean[] canDeleteBlock = new boolean[256];
        private final Map<Integer, PlayerState> players = new HashMap<>();
        private final Map<Integer, PlayerListEntry> playerList = new TreeMap<>();
        private final Map<Integer, SelectionBox> selections = new TreeMap<>();
        private final ArrayDeque<String> chat = new ArrayDeque<>();
        private final Map<Character, Color> chatColors = new HashMap<>(classicChatColors());
        private final Block[] hotbar = {
                Block.GRASS, Block.DIRT, Block.STONE, Block.SAND, Block.WOOD,
                Block.LEAVES, Block.COBBLESTONE, Block.BRICK, Block.GLASS, Block.WATER,
                Block.COAL_ORE, Block.IRON_ORE, Block.CRYSTAL_ORE
        };
        private final int[] hotbarBlockIds = new int[hotbar.length];
        private final Timer timer;
        private double x;
        private double y;
        private double z;
        private double velocityY;
        private double yaw = 0.6;
        private double pitch = -0.12;
        private double timeOfDay = 0.25;
        private double jumpVelocity = 7.0;
        private int selected;
        private int weatherType;
        private final Color[] environmentColors = new Color[8];
        private int lastMouseX = -1;
        private int lastMouseY = -1;
        private long lastFrameNanos = System.nanoTime();
        private long lastSaveNanos = System.nanoTime();
        private long lastPositionNanos;
        private ClassicClient client;
        private boolean creative;
        private boolean onlineMap;
        private boolean onlinePositionReady;
        private boolean paused;
        private boolean showPlayerList;
        private boolean serverHackControlReceived;
        private boolean serverCanFly;
        private boolean serverCanNoclip;
        private boolean serverCanSpeed;
        private boolean canChangeSelected = true;
        private boolean dayCycle = true;
        private boolean dirty;
        private String status = "Welcome to Zephyr";

        GamePanel(ConnectionOptions options) {
            GameSave save = null;
            if (Files.exists(SAVE_FILE)) {
                try {
                    save = GameSave.load(SAVE_FILE);
                    status = "Loaded your saved world";
                } catch (IOException e) {
                    status = "Save could not be loaded: " + e.getMessage();
                }
            }
            world = save == null ? new World(56, 24, 56, System.currentTimeMillis()) : save.world;
            x = save == null ? world.width / 2.0 + 0.5 : save.x;
            z = save == null ? world.depth / 2.0 + 0.5 : save.z;
            y = save == null ? world.heightAt((int) x, (int) z) + 1.01 : save.y;
            if (save != null) {
                yaw = save.yaw;
                pitch = save.pitch;
                creative = save.creative;
                timeOfDay = save.timeOfDay;
                selected = save.selected % hotbar.length;
                dayCycle = save.dayCycle;
            }
            setPreferredSize(new Dimension(1100, 700));
            setFocusable(true);
            setFocusTraversalKeysEnabled(false);
            java.util.Arrays.fill(canPlaceBlock, true);
            java.util.Arrays.fill(canDeleteBlock, true);
            for (int i = 0; i < hotbar.length; i++) hotbarBlockIds[i] = hotbar[i].classicId();
            addKeyListener(this);
            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    if (paused) {
                        handleMenuClick(e.getX(), e.getY());
                        return;
                    }
                    int clickButton = playerClickButton(e.getButton());
                    if (clickButton >= 0) sendPlayerClick(clickButton, true);
                    if (e.getButton() == MouseEvent.BUTTON1) editTarget(false);
                    if (e.getButton() == MouseEvent.BUTTON3) editTarget(true);
                    lastMouseX = e.getX();
                    lastMouseY = e.getY();
                }

                @Override public void mouseReleased(MouseEvent e) {
                    if (!paused) {
                        int clickButton = playerClickButton(e.getButton());
                        if (clickButton >= 0) sendPlayerClick(clickButton, false);
                    }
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
                    selectHotbarSlot(Math.floorMod(selected + e.getWheelRotation(), hotbar.length));
                    repaint();
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
            timer = new Timer(16, event -> tick());
            timer.start();
            if (options != null) {
                creative = false;
                connect(options);
            }
        }

        private void tick() {
            long now = System.nanoTime();
            double dt = Math.min((now - lastFrameNanos) / 1_000_000_000.0, 0.05);
            lastFrameNanos = now;
            if (!paused) {
                move(dt);
                if (dayCycle) timeOfDay = (timeOfDay + dt / 240.0) % 1.0;
            }
            if (client != null && onlinePositionReady && now - lastPositionNanos >= 50_000_000L) {
                lastPositionNanos = now;
                try {
                    client.sendPosition(x, y, z, Math.toDegrees(yaw), Math.toDegrees(pitch),
                            hotbarBlockIds[selected]);
                } catch (IOException e) {
                    status = "Position update failed: " + e.getMessage();
                }
            }
            if (dirty && now - lastSaveNanos >= 30_000_000_000L) saveWorld();
            repaint();
        }

        private void connect(ConnectionOptions options) {
            try {
                client = ClassicClient.connect(options.address, options.username, options.mppass,
                        new ClassicClient.Listener() {
                            @Override public void onStatus(String message) {
                                onUi(() -> status = message);
                            }

                            @Override public void onServerInfo(String name, String motd, int userType) {
                                onUi(() -> status = name + " — " + motd);
                            }

                            @Override public void onWorldLoaded(
                                    int width, int height, int depth, byte[] blocks) {
                                onUi(() -> {
                                    world = World.fromClassicMap(width, height, depth, blocks);
                                    x = width / 2.0;
                                    z = depth / 2.0;
                                    y = world.heightAt((int) x, (int) z) + 1.01;
                                    onlineMap = true;
                                    dirty = false;
                                    status = "Connected to multiplayer world";
                                });
                            }

                            @Override public void onBlockChanged(int bx, int by, int bz, int block) {
                                onUi(() -> world.set(bx, by, bz, Block.fromClassicId(block)));
                            }

                            @Override public void onChat(int playerId, String message) {
                                onUi(() -> {
                                    if (chat.size() >= 6) chat.removeFirst();
                                    chat.addLast(message);
                                });
                            }

                            @Override public void onEntityAdded(
                                    int id, String name, int bx, int by, int bz, int playerYaw, int playerPitch) {
                                onUi(() -> {
                                    PlayerListEntry listEntry = playerList.get(id);
                                    String displayName = listEntry == null ? name : listEntry.displayName();
                                    PlayerState player = new PlayerState(id, displayName, bx / 32.0,
                                            (by - 51) / 32.0, bz / 32.0,
                                            playerYaw * Math.PI * 2.0 / 256.0,
                                            playerPitch * Math.PI * 2.0 / 256.0);
                                    if (id == 255) {
                                        x = player.x;
                                        y = player.y;
                                        z = player.z;
                                        yaw = player.yaw;
                                        pitch = player.pitch;
                                        onlinePositionReady = true;
                                    } else {
                                        players.put(id, player);
                                    }
                                });
                            }

                            @Override public void onPlayerListEntry(
                                    int id, String name, String listName, String groupName, int groupRank) {
                                onUi(() -> {
                                    PlayerListEntry entry = new PlayerListEntry(
                                            id, name, listName, groupName, groupRank);
                                    playerList.put(id, entry);
                                    PlayerState player = players.get(id);
                                    if (player != null) player.name = entry.displayName();
                                });
                            }

                            @Override public void onPlayerListRemoved(int id) {
                                onUi(() -> playerList.remove(id));
                            }

                            @Override public void onWeatherChanged(int weather) {
                                onUi(() -> weatherType = weather);
                            }

                            @Override public void onEnvironmentColor(
                                    int variable, int red, int green, int blue, boolean reset) {
                                onUi(() -> environmentColors[variable] = reset
                                        ? null : new Color(red, green, blue));
                            }

                            @Override public void onSelectionAdded(ClassicClient.Selection value) {
                                onUi(() -> selections.put(value.id(), new SelectionBox(value,
                                        new Color(value.red(), value.green(), value.blue(), value.alpha()))));
                            }

                            @Override public void onSelectionRemoved(int id) {
                                onUi(() -> selections.remove(id));
                            }

                            @Override public void onHeldBlock(int blockId, boolean canChange) {
                                onUi(() -> {
                                    int slot = -1;
                                    for (int i = 0; i < hotbarBlockIds.length; i++) {
                                        if (hotbarBlockIds[i] == blockId) {
                                            slot = i;
                                            break;
                                        }
                                    }
                                    if (slot < 0) {
                                        hotbarBlockIds[selected] = blockId;
                                        hotbar[selected] = Block.fromClassicId(blockId);
                                    } else {
                                        selected = slot;
                                    }
                                    canChangeSelected = canChange;
                                });
                            }

                            @Override public void onHotbarSlot(int slot, int blockId) {
                                onUi(() -> {
                                    if (slot < 9) {
                                        hotbarBlockIds[slot] = blockId;
                                        hotbar[slot] = Block.fromClassicId(blockId);
                                    }
                                });
                            }

                            @Override public void onTextColor(
                                    int code, int red, int green, int blue, int alpha) {
                                onUi(() -> chatColors.put((char) code,
                                        new Color(red, green, blue, alpha)));
                            }

                            @Override public void onHackControl(
                                    boolean canFly, boolean canNoclip, boolean canSpeed,
                                    boolean canRespawn, boolean canUseThirdPerson, int jumpHeight) {
                                onUi(() -> {
                                    serverHackControlReceived = true;
                                    serverCanFly = canFly;
                                    serverCanNoclip = canNoclip;
                                    serverCanSpeed = canSpeed;
                                    jumpVelocity = jumpHeight == 0xFFFF ? 7.0
                                            : Math.sqrt(36.0 * jumpHeight / 32.0);
                                    if (!canFly && creative) {
                                        creative = false;
                                        velocityY = 0;
                                    }
                                });
                            }

                            @Override public void onBlockPermissions(
                                    int blockId, boolean canPlace, boolean canDelete) {
                                onUi(() -> {
                                    if (blockId < canPlaceBlock.length) {
                                        canPlaceBlock[blockId] = canPlace;
                                        canDeleteBlock[blockId] = canDelete;
                                    }
                                });
                            }

                            @Override public void onBlockDefined(
                                    int id, String name, int collideType, int topTexture, int sideTexture,
                                    int bottomTexture, boolean blocksLight, int shape, int drawType) {
                                onUi(() -> Block.fromClassicId(id).applyServerDefinition(name,
                                        collideType, topTexture, sideTexture, bottomTexture,
                                        blocksLight, shape, drawType));
                            }

                            @Override public void onBlockUndefined(int id) {
                                onUi(() -> Block.fromClassicId(id).resetServerDefinition());
                            }

                            @Override public void onEntityMoved(
                                    int id, int bx, int by, int bz, int playerYaw, int playerPitch,
                                    boolean relative, boolean hasPosition, boolean hasOrientation) {
                                onUi(() -> {
                                    if (id == 255) {
                                        if (hasPosition) {
                                            x = relative ? x + bx / 32.0 : bx / 32.0;
                                            y = relative ? y + by / 32.0 : (by - 51) / 32.0;
                                            z = relative ? z + bz / 32.0 : bz / 32.0;
                                        }
                                        if (hasOrientation) {
                                            yaw = playerYaw * Math.PI * 2.0 / 256.0;
                                            pitch = playerPitch * Math.PI * 2.0 / 256.0;
                                        }
                                    } else {
                                        PlayerState player = players.get(id);
                                        if (player != null) {
                                            if (hasPosition) {
                                                player.x = relative ? player.x + bx / 32.0 : bx / 32.0;
                                                player.y = relative ? player.y + by / 32.0 : (by - 51) / 32.0;
                                                player.z = relative ? player.z + bz / 32.0 : bz / 32.0;
                                            }
                                            if (hasOrientation) {
                                                player.yaw = playerYaw * Math.PI * 2.0 / 256.0;
                                                player.pitch = playerPitch * Math.PI * 2.0 / 256.0;
                                            }
                                        }
                                    }
                                });
                            }

                            @Override public void onEntityRemoved(int id) {
                                onUi(() -> players.remove(id));
                            }

                            @Override public void onDisconnected(String reason) {
                                onUi(() -> status = "Disconnected: " + reason);
                            }
                        });
                status = "Connecting to " + options.address;
            } catch (IllegalArgumentException e) {
                status = "Invalid server address: " + e.getMessage();
            }
        }

        private void onUi(Runnable action) {
            SwingUtilities.invokeLater(() -> {
                action.run();
                repaint();
            });
        }

        private void closeNetwork() {
            if (client != null) client.close();
        }

        private void move(double dt) {
            double forward = axis(KeyEvent.VK_W, KeyEvent.VK_S);
            double sideways = axis(KeyEvent.VK_D, KeyEvent.VK_A);
            double length = Math.hypot(forward, sideways);
            if (length > 0) {
                forward /= length;
                sideways /= length;
                boolean speedAllowed = client == null || !serverHackControlReceived || serverCanSpeed;
                double speed = creative || keys[KeyEvent.VK_CONTROL] && speedAllowed ? 9.0 : 4.5;
                double dx = (Math.sin(yaw) * forward + Math.cos(yaw) * sideways) * speed * dt;
                double dz = (Math.cos(yaw) * forward - Math.sin(yaw) * sideways) * speed * dt;
                boolean noClip = creative && (client == null
                        || !serverHackControlReceived || serverCanNoclip);
                if (noClip || !collides(x + dx, y, z)) x += dx;
                if (noClip || !collides(x, y, z + dz)) z += dz;
            }

            if (creative) {
                double nextY = y + axis(KeyEvent.VK_SPACE, KeyEvent.VK_SHIFT) * 9.0 * dt;
                boolean noClip = client == null || !serverHackControlReceived || serverCanNoclip;
                if (noClip || !collides(x, nextY, z)) y = nextY;
                y = clamp(y, 1.0, world.height - 2.0);
                velocityY = 0;
                return;
            }
            if (keys[KeyEvent.VK_SPACE] && onGround()) velocityY = jumpVelocity;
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
            if (client != null && !onlineMap) {
                status = "Wait for the server map before editing";
                return;
            }
            Hit hit = currentTarget();
            if (hit == null) return;
            int permissionBlock = place ? hotbarBlockIds[selected]
                    : world.get(hit.x, hit.y, hit.z).classicId();
            boolean permitted = place ? canPlaceBlock[permissionBlock] : canDeleteBlock[permissionBlock];
            if (!permitted) {
                status = place ? "The server prevents placing this block"
                        : "The server prevents deleting this block";
                return;
            }
            if (place) {
                if (hit.previous == null) return;
                Block block = hotbar[selected];
                if (!collides(hit.previous.x + 0.5, hit.previous.y, hit.previous.z + 0.5)) {
                    updateBlock(hit.previous.x, hit.previous.y, hit.previous.z, block, true);
                }
            } else {
                updateBlock(hit.x, hit.y, hit.z, hotbar[selected], false);
            }
        }

        private Hit currentTarget() {
            return world.raycast(x, y + 1.62, z, Math.sin(yaw) * Math.cos(pitch),
                    Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch), 7.0);
        }

        private void sendPlayerClick(int button, boolean pressed) {
            if (client == null) return;
            Hit hit = currentTarget();
            int face = hit == null ? 255 : targetFace(hit);
            int targetId = targetEntityId();
            try {
                client.sendPlayerClick(button, pressed, yaw, pitch, targetId,
                        hit == null ? 0 : hit.x, hit == null ? 0 : hit.y,
                        hit == null ? 0 : hit.z, face);
            } catch (IOException | IllegalArgumentException e) {
                status = "Player click update failed: " + e.getMessage();
            }
        }

        private int targetEntityId() {
            double directionX = Math.sin(yaw) * Math.cos(pitch);
            double directionY = Math.sin(pitch);
            double directionZ = Math.cos(yaw) * Math.cos(pitch);
            double eyeY = y + 1.62;
            double closestDistance = 7.0;
            int closestId = 255;
            for (PlayerState player : players.values()) {
                double dx = player.x - x;
                double dy = player.y + 0.9 - eyeY;
                double dz = player.z - z;
                double distance = dx * directionX + dy * directionY + dz * directionZ;
                if (distance < 0 || distance > closestDistance) continue;
                double missX = dx - directionX * distance;
                double missY = dy - directionY * distance;
                double missZ = dz - directionZ * distance;
                if (missX * missX + missY * missY + missZ * missZ < 0.45 * 0.45) {
                    closestDistance = distance;
                    closestId = player.id;
                }
            }
            return closestId;
        }

        private static int targetFace(Hit hit) {
            int dx = hit.previous.x - hit.x;
            int dy = hit.previous.y - hit.y;
            int dz = hit.previous.z - hit.z;
            if (dx > 0) return 0;
            if (dx < 0) return 1;
            if (dy > 0) return 2;
            if (dy < 0) return 3;
            if (dz > 0) return 4;
            if (dz < 0) return 5;
            return 255;
        }

        private static int playerClickButton(int button) {
            return switch (button) {
                case MouseEvent.BUTTON1 -> 0;
                case MouseEvent.BUTTON3 -> 1;
                case MouseEvent.BUTTON2 -> 2;
                default -> -1;
            };
        }

        private void updateBlock(int bx, int by, int bz, Block block, boolean place) {
            if (client != null) {
                try {
                    client.sendBlockChange(bx, by, bz, place, hotbarBlockIds[selected]);
                } catch (IOException e) {
                    status = "Block update failed: " + e.getMessage();
                }
            } else {
                world.set(bx, by, bz, place ? block : Block.AIR);
                dirty = true;
            }
        }

        private void selectHotbarSlot(int slot) {
            if (slot == selected) return;
            if (!canChangeSelected) {
                status = "The server locked the held block";
                return;
            }
            selected = slot;
        }

        private void saveWorld() {
            if (client != null) {
                status = "Multiplayer worlds are saved by the server";
                repaint();
                return;
            }
            try {
                world.save(SAVE_FILE, x, y, z, yaw, pitch, creative, timeOfDay, selected, dayCycle);
                dirty = false;
                lastSaveNanos = System.nanoTime();
                status = "World saved";
            } catch (IOException e) {
                status = "Save failed: " + e.getMessage();
            }
            repaint();
        }

        private void handleMenuClick(int mouseX, int mouseY) {
            int button = menuButtonAt(mouseX, mouseY, getWidth(), getHeight());
            if (button == 0) paused = false;
            if (button == 1) saveWorld();
            if (button == 2) {
                creative = !creative;
                velocityY = 0;
                status = creative ? "Creative flight enabled" : "Creative flight disabled";
            }
            if (button == 3) dayCycle = !dayCycle;
            if (button == 4) {
                saveWorld();
                frameClose();
            }
            repaint();
        }

        private void frameClose() {
            SwingUtilities.getWindowAncestor(this).dispose();
        }

        private static int menuButtonAt(int mouseX, int mouseY, int width, int height) {
            int buttonWidth = 250;
            int buttonHeight = 42;
            int gap = 10;
            int count = 5;
            int left = (width - buttonWidth) / 2;
            int top = (height - (count * buttonHeight + (count - 1) * gap)) / 2 + 5;
            if (mouseX < left || mouseX >= left + buttonWidth) return -1;
            for (int i = 0; i < count; i++) {
                int buttonTop = top + i * (buttonHeight + gap);
                if (mouseY >= buttonTop && mouseY < buttonTop + buttonHeight) return i;
            }
            return -1;
        }

        @Override public void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            new Renderer(world, x, y + 1.62, z, yaw, pitch, timeOfDay, weatherType,
                    environmentColors, players.values(), selections.values(),
                    getWidth(), getHeight()).draw(g);
            drawHud(g);
            drawPlayerList(g);
            if (paused) drawPauseMenu(g);
            g.dispose();
        }

        private void drawPlayerList(Graphics2D g) {
            if (!showPlayerList || playerList.isEmpty()) return;
            int panelWidth = Math.min(430, getWidth() - 32);
            int rowHeight = 24;
            int panelHeight = Math.min(54 + playerList.size() * rowHeight, getHeight() - 32);
            int left = (getWidth() - panelWidth) / 2;
            int top = 16;
            g.setColor(new Color(7, 18, 30, 220));
            g.fillRoundRect(left, top, panelWidth, panelHeight, 12, 12);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            g.setColor(Color.WHITE);
            g.drawString("Players (" + playerList.size() + ")", left + 16, top + 23);

            Shape oldClip = g.getClip();
            g.clipRect(left, top + 34, panelWidth, panelHeight - 38);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
            int rowY = top + 54;
            for (PlayerListEntry entry : playerList.values()) {
                String label = entry.groupName().isBlank() ? entry.displayName()
                        : entry.groupName() + "  " + entry.displayName();
                g.setColor(new Color(235, 242, 248));
                g.drawString(label, left + 16, rowY);
                if (entry.groupRank() > 0) {
                    String rank = Integer.toString(entry.groupRank());
                    int rankWidth = g.getFontMetrics().stringWidth(rank);
                    g.setColor(new Color(183, 199, 215));
                    g.drawString(rank, left + panelWidth - rankWidth - 16, rowY);
                }
                rowY += rowHeight;
            }
            g.setClip(oldClip);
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
            g.fillRoundRect(16, 16, 340, 96, 12, 12);
            g.setColor(Color.WHITE);
            g.drawString("Z E P H Y R", 30, 40);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            g.drawString("WASD move  |  SPACE jump / fly  |  drag to look", 30, 61);
            g.drawString("Mine/place: mouse  |  1-0, -, =, [ or wheel: blocks", 30, 79);
            g.drawString(creative ? "CREATIVE FLIGHT" : status, 30, 99);
            int chatY = height - 90;
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
            for (String line : chat) {
                String plainText = plainChatText(line);
                g.setColor(new Color(5, 12, 22, 185));
                g.fillRoundRect(14, chatY - 16, Math.min(width - 28,
                        g.getFontMetrics().stringWidth(plainText) + 18), 21, 6, 6);
                drawColoredChat(g, line, 22, chatY);
                chatY -= 25;
            }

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
                g.drawString(slotKey(i), bx + 4, barY + 14);
            }
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            g.setColor(new Color(255, 255, 255, 210));
            g.drawString(hotbar[selected].label, startX, barY - 8);
        }

        private String plainChatText(String message) {
            StringBuilder plain = new StringBuilder(message.length());
            for (int i = 0; i < message.length(); i++) {
                if (message.charAt(i) == '&' && i + 1 < message.length()) {
                    char code = message.charAt(i + 1);
                    if (Character.toLowerCase(code) == 'r' || colorForCode(code) != null) {
                        i++;
                        continue;
                    }
                }
                plain.append(message.charAt(i));
            }
            return plain.toString();
        }

        private void drawColoredChat(Graphics2D g, String message, int x, int y) {
            StringBuilder segment = new StringBuilder();
            Color color = Color.WHITE;
            int drawX = x;
            for (int i = 0; i < message.length(); i++) {
                if (message.charAt(i) == '&' && i + 1 < message.length()) {
                    char code = message.charAt(i + 1);
                    Color next = Character.toLowerCase(code) == 'r' ? Color.WHITE : colorForCode(code);
                    if (next != null) {
                        drawX = drawChatSegment(g, segment, drawX, y, color);
                        segment.setLength(0);
                        color = next;
                        i++;
                        continue;
                    }
                }
                segment.append(message.charAt(i));
            }
            drawChatSegment(g, segment, drawX, y, color);
        }

        private Color colorForCode(char code) {
            Color color = chatColors.get(code);
            return color == null ? chatColors.get(Character.toLowerCase(code)) : color;
        }

        private int drawChatSegment(Graphics2D g, StringBuilder segment, int x, int y, Color color) {
            if (segment.isEmpty()) return x;
            g.setColor(color);
            String text = segment.toString();
            g.drawString(text, x, y);
            return x + g.getFontMetrics().stringWidth(text);
        }

        private static String slotKey(int index) {
            if (index < 9) return Integer.toString(index + 1);
            if (index == 9) return "0";
            return index == 10 ? "-" : index == 11 ? "=" : "[";
        }

        private void drawPauseMenu(Graphics2D g) {
            g.setColor(new Color(5, 12, 22, 175));
            g.fillRect(0, 0, getWidth(), getHeight());
            int buttonWidth = 250;
            int buttonHeight = 42;
            int gap = 10;
            int count = 5;
            int left = (getWidth() - buttonWidth) / 2;
            int top = (getHeight() - (count * buttonHeight + (count - 1) * gap)) / 2 + 5;
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
            g.setColor(Color.WHITE);
            String title = "PAUSED";
            g.drawString(title, (getWidth() - g.getFontMetrics().stringWidth(title)) / 2, top - 22);
            String[] labels = {
                    "RESUME",
                    "SAVE WORLD",
                    "CREATIVE FLIGHT: " + (creative ? "ON" : "OFF"),
                    "DAY / NIGHT CYCLE: " + (dayCycle ? "ON" : "OFF"),
                    "SAVE AND QUIT"
            };
            for (int i = 0; i < labels.length; i++) {
                int buttonTop = top + i * (buttonHeight + gap);
                g.setColor(new Color(30, 52, 73, 235));
                g.fillRoundRect(left, buttonTop, buttonWidth, buttonHeight, 10, 10);
                g.setColor(new Color(155, 194, 224));
                g.drawRoundRect(left, buttonTop, buttonWidth, buttonHeight, 10, 10);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
                FontMetrics metrics = g.getFontMetrics();
                g.setColor(Color.WHITE);
                g.drawString(labels[i], left + (buttonWidth - metrics.stringWidth(labels[i])) / 2,
                        buttonTop + (buttonHeight + metrics.getAscent()) / 2 - 3);
            }
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            g.setColor(new Color(230, 238, 245));
            String hint = "Press ESC to resume  |  F5 to save  |  G toggles flight";
            g.drawString(hint, (getWidth() - g.getFontMetrics().stringWidth(hint)) / 2,
                    top + count * (buttonHeight + gap) + 2);
        }

        @Override public void keyPressed(KeyEvent e) {
            int code = e.getKeyCode();
            if (code == KeyEvent.VK_ESCAPE) {
                paused = !paused;
                java.util.Arrays.fill(keys, false);
                showPlayerList = false;
                return;
            }
            if (code == KeyEvent.VK_F5) {
                saveWorld();
                return;
            }
            if (code == KeyEvent.VK_TAB) {
                showPlayerList = true;
                return;
            }
            if (paused) return;
            if (code < keys.length) keys[code] = true;
            if (code >= KeyEvent.VK_1 && code <= KeyEvent.VK_9) selectHotbarSlot(code - KeyEvent.VK_1);
            if (code == KeyEvent.VK_0) selectHotbarSlot(9);
            if (code == KeyEvent.VK_MINUS) selectHotbarSlot(10);
            if (code == KeyEvent.VK_EQUALS) selectHotbarSlot(11);
            if (code == KeyEvent.VK_OPEN_BRACKET) selectHotbarSlot(12);
            if (code == KeyEvent.VK_G) {
                if (client != null && serverHackControlReceived && !serverCanFly) {
                    status = "The server has disabled flying";
                    return;
                }
                creative = !creative;
                velocityY = 0;
                status = creative ? "Creative flight enabled" : "Creative flight disabled";
            }
            if (code == KeyEvent.VK_T && client != null) {
                String message = JOptionPane.showInputDialog(this, "Message", "Chat",
                        JOptionPane.PLAIN_MESSAGE);
                if (message != null && !message.isBlank()) {
                    try {
                        client.sendChat(message);
                    } catch (IOException ex) {
                        status = "Chat send failed: " + ex.getMessage();
                    }
                }
            }
        }

        @Override public void keyReleased(KeyEvent e) {
            int code = e.getKeyCode();
            if (code < keys.length) keys[code] = false;
            if (code == KeyEvent.VK_TAB) showPlayerList = false;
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
        private final double timeOfDay;
        private final int weatherType;
        private final Color[] environmentColors;
        private final Iterable<PlayerState> players;
        private final Iterable<SelectionBox> selections;
        private final int width;
        private final int height;
        private final double focal;

        Renderer(World world, double cameraX, double cameraY, double cameraZ,
                 double yaw, double pitch, double timeOfDay, int weatherType,
                 Color[] environmentColors, Iterable<PlayerState> players,
                 Iterable<SelectionBox> selections,
                 int width, int height) {
            this.world = world;
            this.cameraX = cameraX;
            this.cameraY = cameraY;
            this.cameraZ = cameraZ;
            this.yaw = yaw;
            this.pitch = pitch;
            this.timeOfDay = timeOfDay;
            this.weatherType = weatherType;
            this.environmentColors = environmentColors;
            this.players = players;
            this.selections = selections;
            this.width = width;
            this.height = height;
            this.focal = Math.min(width, height) * 0.92;
        }

        void draw(Graphics2D g) {
            double daylight = Math.max(0.0, Math.sin(timeOfDay * Math.PI * 2.0));
            double skyLight = 0.18 + daylight * 0.82;
            Color customSky = environmentColors[5] != null
                    ? environmentColors[5] : environmentColors[0];
            Color sky = customSky == null
                    ? blend(new Color(10, 19, 47), new Color(82, 155, 217), skyLight)
                    : customSky;
            Color horizon = environmentColors[2] != null ? environmentColors[2]
                    : customSky == null
                    ? blend(new Color(36, 44, 71), new Color(197, 224, 231), skyLight)
                    : blend(customSky, new Color(197, 224, 231), 0.2);
            g.setPaint(new GradientPaint(0, 0, sky, 0, height, horizon));
            g.fillRect(0, 0, width, height);
            drawSkyFeatures(g, daylight);
            List<Face> faces = new ArrayList<>();
            int minX = Math.max(0, (int) cameraX - 25);
            int maxX = Math.min(world.width - 1, (int) cameraX + 25);
            int minZ = Math.max(0, (int) cameraZ - 25);
            int maxZ = Math.min(world.depth - 1, (int) cameraZ + 25);
            for (int bx = minX; bx <= maxX; bx++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    for (int by = 0; by < world.height; by++) {
                        Block block = world.get(bx, by, bz);
                        if (!block.renderable) continue;
                        double dx = bx + 0.5 - cameraX;
                        double dz = bz + 0.5 - cameraZ;
                        if (dx * dx + dz * dz > 625) continue;
                        for (int side = 0; side < FACES.length; side++) {
                            int[] normal = NORMALS[side];
                            Block neighbor = world.get(
                                    bx + normal[0], by + normal[1], bz + normal[2]);
                            if (neighbor.opaque || neighbor == block
                                    || block.liquid && neighbor.liquid) continue;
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
                                double ambient = 0.30 + daylight * 0.70;
                                double light = (side == 2 ? 1.0 : side == 3 ? 0.52 : 0.78) * ambient;
                                Color faceColor = shade(block.faceColor(side), light);
                                if (side == 3 && environmentColors[3] != null) {
                                    faceColor = blend(faceColor, environmentColors[3], 0.35);
                                }
                                if (environmentColors[2] != null) {
                                    double fog = clamp((depthSum / 4.0 - 12.0) / 18.0, 0, 0.88);
                                    faceColor = blend(faceColor, environmentColors[2], fog);
                                }
                                faces.add(new Face(points, depthSum / 4.0, faceColor,
                                        block.texture(side)));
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
                drawTexturedFace(g, face.texture, face.points);
                g.setColor(new Color(22, 35, 40, 35));
                g.drawPolygon(polygon);
            }
            drawWeather(g);
            drawSelections(g);
            drawPlayers(g);
            drawTarget(g);
        }

        private void drawSelections(Graphics2D g) {
            Stroke oldStroke = g.getStroke();
            Color oldColor = g.getColor();
            g.setStroke(new BasicStroke(1.5f));
            for (SelectionBox selection : selections) {
                double minX = Math.min(selection.x1, selection.x2) - 1.0 / 32.0;
                double minY = Math.min(selection.y1, selection.y2) - 1.0 / 32.0;
                double minZ = Math.min(selection.z1, selection.z2) - 1.0 / 32.0;
                double maxX = Math.max(selection.x1, selection.x2) + 1.0 / 32.0;
                double maxY = Math.max(selection.y1, selection.y2) + 1.0 / 32.0;
                double maxZ = Math.max(selection.z1, selection.z2) + 1.0 / 32.0;
                Point2D.Double[] corners = new Point2D.Double[8];
                for (int i = 0; i < corners.length; i++) {
                    double wx = (i & 1) == 0 ? minX : maxX;
                    double wy = (i & 2) == 0 ? minY : maxY;
                    double wz = (i & 4) == 0 ? minZ : maxZ;
                    Point2D.Double[] projected = project(wx, wy, wz);
                    corners[i] = projected == null ? null : projected[0];
                }
                g.setColor(selection.color);
                for (int i = 0; i < corners.length; i++) {
                    for (int axis = 0; axis < 3; axis++) {
                        int bit = 1 << axis;
                        if ((i & bit) != 0 || corners[i] == null || corners[i | bit] == null) continue;
                        g.drawLine((int) corners[i].x, (int) corners[i].y,
                                (int) corners[i | bit].x, (int) corners[i | bit].y);
                    }
                }
            }
            g.setStroke(oldStroke);
            g.setColor(oldColor);
        }

        private void drawSkyFeatures(Graphics2D g, double daylight) {
            Color sun = environmentColors[4];
            if (sun != null && daylight > 0) {
                g.setColor(sun);
                int diameter = Math.max(24, Math.min(width, height) / 12);
                g.fillOval(width * 3 / 4, height / 8, diameter, diameter);
            }
            Color clouds = environmentColors[1];
            if (clouds != null) {
                g.setColor(new Color(clouds.getRed(), clouds.getGreen(), clouds.getBlue(), 150));
                int drift = (int) (System.nanoTime() / 100_000_000L % Math.max(width, 1));
                for (int i = 0; i < 4; i++) {
                    int cloudX = Math.floorMod(i * width / 4 + drift, width);
                    int cloudY = height / 7 + i % 2 * height / 16;
                    g.fillOval(cloudX, cloudY, Math.max(60, width / 7), 18);
                    g.fillOval(cloudX + 18, cloudY - 8, Math.max(40, width / 10), 20);
                }
            }
        }

        private void drawWeather(Graphics2D g) {
            if (weatherType == 0) return;
            long tick = System.nanoTime() / 35_000_000L;
            if (weatherType == 1) {
                g.setColor(new Color(190, 208, 225, 125));
                for (int i = 0; i < 180; i++) {
                    int px = (int) Math.floorMod(i * 83L + tick * 3, width);
                    int py = (int) Math.floorMod(i * 47L + tick * 11, height);
                    g.drawLine(px, py, px - 4, py + 11);
                }
            } else if (weatherType == 2) {
                g.setColor(new Color(245, 249, 255, 190));
                for (int i = 0; i < 110; i++) {
                    int px = (int) Math.floorMod(i * 71L + tick, width);
                    int py = (int) Math.floorMod(i * 53L + tick * 3, height);
                    g.fillOval(px, py, 3, 3);
                }
            }
        }

        private void drawPlayers(Graphics2D g) {
            for (PlayerState player : players) {
                double dx = player.x - cameraX;
                double dy = player.y + 0.9 - cameraY;
                double dz = player.z - cameraZ;
                if (dx * dx + dy * dy + dz * dz > 1600) continue;
                List<PlayerFace> faces = new ArrayList<>();
                Color shirt = Color.getHSBColor((player.id * 0.61803398875f) % 1.0f, 0.58f, 0.82f);
                Color pants = new Color(65, 77, 132);
                Color skin = new Color(224, 179, 139);
                addPlayerCuboid(faces, player, -0.21, 0.0, -0.12, -0.02, 0.65, 0.12, pants, 0);
                addPlayerCuboid(faces, player, 0.02, 0.0, -0.12, 0.21, 0.65, 0.12, pants, 0);
                addPlayerCuboid(faces, player, -0.24, 0.65, -0.14, 0.24, 1.4, 0.14, shirt, 0);
                addPlayerCuboid(faces, player, -0.36, 0.67, -0.12, -0.24, 1.35, 0.12, shirt, 0);
                addPlayerCuboid(faces, player, 0.24, 0.67, -0.12, 0.36, 1.35, 0.12, shirt, 0);
                addPlayerCuboid(faces, player, -0.22, 1.43, -0.18, 0.22, 1.87, 0.18, skin, player.pitch);
                faces.sort((a, b) -> Double.compare(b.depth, a.depth));
                for (PlayerFace face : faces) {
                    Polygon polygon = new Polygon();
                    for (Point2D.Double point : face.points) {
                        polygon.addPoint((int) point.x, (int) point.y);
                    }
                    g.setColor(face.color);
                    g.fillPolygon(polygon);
                    g.setColor(new Color(18, 20, 28, 55));
                    g.drawPolygon(polygon);
                }
                Point2D.Double[] projected = project(player.x, player.y + 1.95, player.z);
                if (projected == null) continue;
                int px = (int) projected[0].x;
                int py = (int) projected[0].y;
                g.setColor(Color.WHITE);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
                g.drawString(player.name, px + 9, py - 5);
            }
        }

        private void addPlayerCuboid(List<PlayerFace> faces, PlayerState player,
                                     double minX, double minY, double minZ,
                                     double maxX, double maxY, double maxZ,
                                     Color color, double headPitch) {
            double yawCos = Math.cos(player.yaw);
            double yawSin = Math.sin(player.yaw);
            double pitchCos = Math.cos(headPitch);
            double pitchSin = Math.sin(headPitch);
            for (int side = 0; side < FACES.length; side++) {
                int[] normal = NORMALS[side];
                double normalY = normal[1] * pitchCos - normal[2] * pitchSin;
                double normalZ = normal[1] * pitchSin + normal[2] * pitchCos;
                double worldNormalX = normal[0] * yawCos + normalZ * yawSin;
                double worldNormalZ = -normal[0] * yawSin + normalZ * yawCos;
                if (worldNormalX * (cameraX - player.x)
                        + normalY * (cameraY - player.y - 0.9)
                        + worldNormalZ * (cameraZ - player.z) <= 0) continue;

                Point2D.Double[] points = new Point2D.Double[4];
                double depth = 0;
                boolean visible = true;
                for (int i = 0; i < points.length; i++) {
                    double[] vertex = FACES[side][i];
                    double localX = minX + vertex[0] * (maxX - minX);
                    double localY = minY + vertex[1] * (maxY - minY);
                    double localZ = minZ + vertex[2] * (maxZ - minZ);
                    if (headPitch != 0) {
                        double relativeY = localY - 1.65;
                        localY = 1.65 + relativeY * pitchCos - localZ * pitchSin;
                        localZ = relativeY * pitchSin + localZ * pitchCos;
                    }
                    double worldX = player.x + localX * yawCos + localZ * yawSin;
                    double worldZ = player.z - localX * yawSin + localZ * yawCos;
                    Point2D.Double[] projected = project(worldX, player.y + localY, worldZ);
                    if (projected == null) {
                        visible = false;
                        break;
                    }
                    points[i] = projected[0];
                    depth += projected[1].x;
                }
                if (visible) {
                    double light = side == 2 ? 1.0 : side == 3 ? 0.58 : 0.78;
                    faces.add(new PlayerFace(points, depth / 4.0, shade(color, light)));
                }
            }
        }

        private void drawTarget(Graphics2D g) {
            double directionX = Math.sin(yaw) * Math.cos(pitch);
            double directionY = Math.sin(pitch);
            double directionZ = Math.cos(yaw) * Math.cos(pitch);
            Hit hit = world.raycast(cameraX, cameraY, cameraZ,
                    directionX, directionY, directionZ, 7.0);
            if (hit == null) return;
            Point2D.Double[] corners = new Point2D.Double[8];
            for (int i = 0; i < corners.length; i++) {
                Point2D.Double[] projected = project(hit.x + (i & 1), hit.y + ((i >> 1) & 1),
                        hit.z + ((i >> 2) & 1));
                if (projected == null) return;
                corners[i] = projected[0];
            }
            g.setColor(new Color(255, 227, 120, 220));
            g.setStroke(new BasicStroke(2));
            for (int i = 0; i < corners.length; i++) {
                for (int axis = 0; axis < 3; axis++) {
                    int other = i ^ (1 << axis);
                    if (i < other) {
                        g.drawLine((int) corners[i].x, (int) corners[i].y,
                                (int) corners[other].x, (int) corners[other].y);
                    }
                }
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
                    (int) (color.getBlue() * light), color.getAlpha());
        }

        private static void drawTexturedFace(
                Graphics2D g, BufferedImage texture, Point2D.Double[] points) {
            Shape previousClip = g.getClip();
            int size = texture.getWidth();
            drawTextureTriangle(g, texture, points[0], points[1], points[2],
                    new AffineTransform(
                            (points[1].x - points[0].x) / size,
                            (points[1].y - points[0].y) / size,
                            (points[2].x - points[1].x) / size,
                            (points[2].y - points[1].y) / size,
                            points[0].x, points[0].y), previousClip);
            drawTextureTriangle(g, texture, points[0], points[2], points[3],
                    new AffineTransform(
                            (points[2].x - points[3].x) / size,
                            (points[2].y - points[3].y) / size,
                            (points[3].x - points[0].x) / size,
                            (points[3].y - points[0].y) / size,
                            points[0].x, points[0].y), previousClip);
            g.setClip(previousClip);
        }

        private static void drawTextureTriangle(Graphics2D g, BufferedImage texture,
                                                Point2D.Double a, Point2D.Double b,
                                                Point2D.Double c, AffineTransform transform,
                                                Shape previousClip) {
            Polygon clip = new Polygon(
                    new int[]{(int) a.x, (int) b.x, (int) c.x},
                    new int[]{(int) a.y, (int) b.y, (int) c.y}, 3);
            g.setClip(previousClip);
            g.clip(clip);
            g.drawImage(texture, transform, null);
            g.setClip(previousClip);
        }

        private static Color blend(Color from, Color to, double amount) {
            double t = clamp(amount, 0, 1);
            return new Color((int) (from.getRed() + (to.getRed() - from.getRed()) * t),
                    (int) (from.getGreen() + (to.getGreen() - from.getGreen()) * t),
                    (int) (from.getBlue() + (to.getBlue() - from.getBlue()) * t));
        }

        private static final class Face {
            final Point2D.Double[] points;
            final double depth;
            final Color color;
            final BufferedImage texture;

            Face(Point2D.Double[] points, double depth, Color color, BufferedImage texture) {
                this.points = points;
                this.depth = depth;
                this.color = color;
                this.texture = texture;
            }
        }

        private static final class PlayerFace {
            final Point2D.Double[] points;
            final double depth;
            final Color color;

            PlayerFace(Point2D.Double[] points, double depth, Color color) {
                this.points = points;
                this.depth = depth;
                this.color = color;
            }
        }
    }

    private static final class PlayerState {
        final int id;
        String name;
        double x;
        double y;
        double z;
        double yaw;
        double pitch;

        PlayerState(int id, String name, double x, double y, double z, double yaw, double pitch) {
            this.id = id;
            this.name = name;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    private static final class SelectionBox {
        final int x1;
        final int y1;
        final int z1;
        final int x2;
        final int y2;
        final int z2;
        final Color color;

        SelectionBox(ClassicClient.Selection selection, Color color) {
            x1 = selection.x1();
            y1 = selection.y1();
            z1 = selection.z1();
            x2 = selection.x2();
            y2 = selection.y2();
            z2 = selection.z2();
            this.color = color;
        }
    }

    private static final class Block {
        private static final Block[] CLASSIC_BLOCKS = new Block[256];
        private static final int TEXTURE_SIZE = 16;
        static final Block AIR = define(0, 0, false, false,
                new Color(0, 0, 0, 0), "Air", false);
        static final Block GRASS = define(2, 1, true, false,
                new Color(94, 160, 77), "Grass", false);
        static final Block DIRT = define(3, 2, true, false,
                new Color(135, 91, 56), "Dirt", false);
        static final Block STONE = define(1, 3, true, false,
                new Color(126, 132, 135), "Stone", false);
        static final Block SAND = define(12, 4, true, false,
                new Color(214, 196, 133), "Sand", false);
        static final Block WOOD = define(17, 5, true, false,
                new Color(132, 95, 57), "Wood", false);
        static final Block LEAVES = define(18, 6, true, false,
                new Color(71, 132, 72), "Leaves", false);
        static final Block COBBLESTONE = define(4, 7, true, false,
                new Color(103, 108, 110), "Cobblestone", false);
        static final Block BRICK = define(45, 8, true, false,
                new Color(164, 83, 64), "Brick", false);
        static final Block GLASS = define(20, 9, true, false,
                new Color(176, 215, 225, 175), "Glass", false);
        static final Block WATER = define(8, 10, false, true,
                new Color(43, 119, 205, 165), "Water", false);
        static final Block SNOW = define(36, 11, true, false,
                new Color(231, 238, 241), "Snow", false);
        static final Block COAL_ORE = define(16, 12, true, false,
                new Color(62, 66, 68), "Coal Ore", true);
        static final Block IRON_ORE = define(15, 13, true, false,
                new Color(180, 119, 91), "Iron Ore", true);
        static final Block CRYSTAL_ORE = define(14, 14, true, false,
                new Color(84, 191, 194), "Crystal Ore", true);

        final int id;
        final int legacySaveId;
        volatile boolean solid;
        volatile boolean liquid;
        volatile boolean opaque;
        volatile boolean renderable;
        volatile Color color;
        volatile String label;
        volatile boolean ore;
        private final boolean defaultSolid;
        private final boolean defaultLiquid;
        private final boolean defaultOpaque;
        private final boolean defaultRenderable;
        private final Color defaultColor;
        private final String defaultLabel;
        private final boolean defaultOre;
        private final BufferedImage[] defaultTextures;
        private final Color[] defaultFaceColors;
        private volatile BufferedImage[] textures;
        private volatile Color[] faceColors;

        private Block(int id, int legacySaveId, boolean solid, boolean liquid,
                      Color color, String label, boolean ore) {
            this.id = id;
            this.legacySaveId = legacySaveId;
            this.solid = solid;
            this.liquid = liquid;
            this.opaque = solid && id != 18 && id != 20;
            this.renderable = id != 0;
            this.color = color;
            this.label = label;
            this.ore = ore;
            this.defaultSolid = solid;
            this.defaultLiquid = liquid;
            this.defaultOpaque = opaque;
            this.defaultRenderable = renderable;
            this.defaultColor = color;
            this.defaultLabel = label;
            this.defaultOre = ore;
            this.defaultTextures = new BufferedImage[6];
            this.defaultFaceColors = new Color[6];
            this.textures = new BufferedImage[6];
            this.faceColors = new Color[6];
            for (int face = 0; face < textures.length; face++) {
                faceColors[face] = faceColorFor(id, color, face);
                textures[face] = createTexture(id, faceColors[face], face);
                defaultFaceColors[face] = faceColors[face];
                defaultTextures[face] = textures[face];
            }
        }

        private static Block define(int id, int legacySaveId, boolean solid, boolean liquid,
                                    Color color, String label, boolean ore) {
            Block block = new Block(id, legacySaveId, solid, liquid, color, label, ore);
            CLASSIC_BLOCKS[id] = block;
            return block;
        }

        private static Color faceColorFor(int id, Color base, int face) {
            if (id == 2 && face != 2) return new Color(135, 91, 56);
            if (id == 17 && (face == 2 || face == 3)) return new Color(165, 126, 77);
            return base;
        }

        private static BufferedImage createTexture(int id, Color base, int face) {
            return createTexture(id, id, base, face);
        }

        private static BufferedImage createTexture(int id, int textureId, Color base, int face) {
            BufferedImage texture = new BufferedImage(
                    TEXTURE_SIZE, TEXTURE_SIZE, BufferedImage.TYPE_INT_ARGB);
            Random random = new Random(((long) id << 32)
                    ^ (long) textureId * 0x9E3779B97F4A7C15L ^ face * 7919L);
            for (int y = 0; y < TEXTURE_SIZE; y++) {
                for (int x = 0; x < TEXTURE_SIZE; x++) {
                    int variation = random.nextInt(41) - 20;
                    if (id == 45 && (y % 5 == 0
                            || (y % 10 < 5 ? x % 8 == 0 : (x + 4) % 8 == 0))) {
                        variation = -36;
                    } else if (id == 17 && face != 2 && face != 3 && x % 4 == 0) {
                        variation = -24;
                    } else if ((id == 8 || id == 9) && y % 5 == 0) {
                        variation = 18;
                    }
                    Color pixel = base;
                    if (id == 2 && face != 2 && y < 2) {
                        pixel = new Color(94, 160, 77);
                    }
                    int alpha = base.getAlpha() == 255 ? 112 : Math.min(82, base.getAlpha() / 2);
                    if (id == 18 && (x * 7 + y * 11) % 17 == 0) alpha = 24;
                    texture.setRGB(x, y, new Color(
                            clamp(pixel.getRed() + variation, 0, 255),
                            clamp(pixel.getGreen() + variation, 0, 255),
                            clamp(pixel.getBlue() + variation, 0, 255), alpha).getRGB());
                }
            }
            return texture;
        }

        static Block fromClassicId(int id) {
            if (id < 0 || id >= CLASSIC_BLOCKS.length) {
                throw new IllegalArgumentException("Classic block ID is outside the byte range");
            }
            Block block = CLASSIC_BLOCKS[id];
            if (block != null) return block;
            block = switch (id) {
                case 7 -> new Block(id, -1, true, false,
                        new Color(67, 67, 67), "Bedrock", false);
                case 9 -> new Block(id, -1, false, true, WATER.color, "Water", false);
                case 10, 11 -> new Block(id, -1, false, true,
                        new Color(231, 104, 35, 185), "Lava", false);
                case 13 -> new Block(id, -1, true, false,
                        new Color(151, 145, 132), "Gravel", false);
                default -> {
                    Color generated = Color.getHSBColor(
                            Math.floorMod(id * 67, 360) / 360.0f, 0.42f, 0.76f);
                    yield new Block(id, -1, true, false, generated, "Block " + id, false);
                }
            };
            CLASSIC_BLOCKS[id] = block;
            return block;
        }

        static Block fromLegacySaveId(int id) throws IOException {
            for (Block block : CLASSIC_BLOCKS) {
                if (block != null && block.legacySaveId == id) return block;
            }
            throw new IOException("Unknown block in legacy save");
        }

        int classicId() {
            return id;
        }

        void applyServerDefinition(String name, int collideType, int topTexture,
                                   int sideTexture, int bottomTexture, boolean blocksLight,
                                   int shape, int drawType) {
            boolean newLiquid = collideType == 1 || collideType == 5 || collideType == 6;
            boolean newSolid = collideType == 2 || collideType == 3
                    || collideType == 4 || collideType == 7;
            Color topColor = textureColor(topTexture);
            Color sideColor = textureColor(sideTexture);
            Color bottomColor = textureColor(bottomTexture);
            Color[] newFaceColors = new Color[6];
            BufferedImage[] newTextures = new BufferedImage[6];
            for (int face = 0; face < newFaceColors.length; face++) {
                newFaceColors[face] = face == 2 ? topColor : face == 3 ? bottomColor : sideColor;
                int textureId = face == 2 ? topTexture : face == 3 ? bottomTexture : sideTexture;
                newTextures[face] = createTexture(id, textureId, newFaceColors[face], face);
            }
            this.solid = newSolid;
            this.liquid = newLiquid;
            this.opaque = blocksLight;
            this.renderable = shape == 0 || drawType != 0;
            this.color = sideColor;
            this.label = name.isBlank() ? "Block " + id : name;
            this.ore = false;
            this.faceColors = newFaceColors;
            this.textures = newTextures;
        }

        void resetServerDefinition() {
            solid = defaultSolid;
            liquid = defaultLiquid;
            opaque = defaultOpaque;
            renderable = defaultRenderable;
            color = defaultColor;
            label = defaultLabel;
            ore = defaultOre;
            faceColors = defaultFaceColors;
            textures = defaultTextures;
        }

        private static Color textureColor(int textureId) {
            float hue = Math.floorMod(textureId * 47, 360) / 360.0f;
            return Color.getHSBColor(hue, 0.38f, 0.76f);
        }

        Color faceColor(int face) {
            return faceColors[face];
        }

        BufferedImage texture(int face) {
            return textures[face];
        }
    }

    private static final class World {
        private static final int SAVE_MAGIC = 0x5A455048;
        private static final int SAVE_VERSION = 2;
        final int width;
        final int height;
        final int depth;
        final long seed;
        private final Block[][][] blocks;
        private final int[][] heights;

        World(int width, int height, int depth, long seed) {
            this(width, height, depth, seed, true);
        }

        private World(int width, int height, int depth, long seed, boolean generate) {
            this.width = width;
            this.height = height;
            this.depth = depth;
            this.seed = seed;
            blocks = new Block[width][height][depth];
            heights = new int[width][depth];
            if (!generate) return;
            for (int bx = 0; bx < width; bx++) {
                for (int bz = 0; bz < depth; bz++) {
                    int surface = 4 + (int) Math.round(
                            Math.sin((bx + seed % 19) * 0.21) * 1.35
                                    + Math.cos((bz - seed % 13) * 0.18) * 1.5
                                    + Math.sin((bx + bz) * 0.12) * 0.8);
                    surface = Math.max(2, Math.min(height - 6, surface));
                    heights[bx][bz] = surface;
                    for (int by = 0; by <= surface; by++) {
                        Block top = surface <= 3 ? Block.SAND
                                : surface >= 7 ? Block.SNOW : Block.GRASS;
                        Block material = by == surface ? top
                                : by >= surface - 3 ? Block.DIRT : Block.STONE;
                        blocks[bx][by][bz] = material;
                    }
                    if (surface < 4) {
                        for (int by = surface + 1; by <= 4 && by < height; by++) {
                            blocks[bx][by][bz] = Block.WATER;
                        }
                    }
                }
            }
            carveCaves(seed);
            addOres(seed);
            addTrees(seed);
        }

        static World fromClassicMap(int width, int height, int depth, byte[] rawBlocks) {
            long volume = (long) width * height * depth;
            if (width < 1 || height < 1 || depth < 1 || volume != rawBlocks.length
                    || volume > 16_777_216L) {
                throw new IllegalArgumentException("Invalid Classic map dimensions");
            }
            World world = new World(width, height, depth, 0, false);
            for (int by = 0; by < height; by++) {
                for (int bz = 0; bz < depth; bz++) {
                    for (int bx = 0; bx < width; bx++) {
                        int index = (by * depth + bz) * width + bx;
                        Block block = Block.fromClassicId(rawBlocks[index] & 0xFF);
                        world.blocks[bx][by][bz] = block;
                        if (block.solid && by > world.heights[bx][bz]) {
                            world.heights[bx][bz] = by;
                        }
                    }
                }
            }
            return world;
        }

        private void carveCaves(long seed) {
            Random random = new Random(seed ^ 0x5DEECE66DL);
            int tunnels = Math.max(5, width * depth / 180);
            for (int tunnel = 0; tunnel < tunnels; tunnel++) {
                int bx = 2 + random.nextInt(Math.max(1, width - 4));
                int bz = 2 + random.nextInt(Math.max(1, depth - 4));
                int by = 2 + random.nextInt(Math.max(1, Math.min(5, height - 4)));
                int length = 12 + random.nextInt(16);
                for (int step = 0; step < length; step++) {
                    int radius = random.nextInt(5) == 0 ? 2 : 1;
                    for (int dx = -radius; dx <= radius; dx++) {
                        for (int dy = -radius; dy <= radius; dy++) {
                            for (int dz = -radius; dz <= radius; dz++) {
                                if (dx * dx + dy * dy + dz * dz > radius * radius + 1) continue;
                                int tx = bx + dx;
                                int ty = by + dy;
                                int tz = bz + dz;
                                if (ty > 1 && tx > 0 && tz > 0 && tx < width - 1
                                        && tz < depth - 1 && ty < heights[tx][tz] - 3
                                        && get(tx, ty, tz) == Block.STONE) {
                                    set(tx, ty, tz, Block.AIR);
                                }
                            }
                        }
                    }
                    bx = clamp(bx + random.nextInt(3) - 1, 2, width - 3);
                    bz = clamp(bz + random.nextInt(3) - 1, 2, depth - 3);
                    by = clamp(by + random.nextInt(3) - 1, 2, Math.min(8, height - 4));
                }
            }
        }

        private void addOres(long seed) {
            Random random = new Random(seed ^ 0x2C9277B5L);
            addOreVeins(random, Block.COAL_ORE, 20, 6);
            addOreVeins(random, Block.IRON_ORE, 13, 5);
            addOreVeins(random, Block.CRYSTAL_ORE, 7, 4);
        }

        private void addOreVeins(Random random, Block ore, int veins, int veinLength) {
            for (int vein = 0; vein < veins; vein++) {
                int bx = 1 + random.nextInt(Math.max(1, width - 2));
                int bz = 1 + random.nextInt(Math.max(1, depth - 2));
                int by = 1 + random.nextInt(Math.max(1, Math.min(10, height - 2)));
                for (int step = 0; step < veinLength; step++) {
                    if (get(bx, by, bz) == Block.STONE) set(bx, by, bz, ore);
                    bx = clamp(bx + random.nextInt(3) - 1, 1, width - 2);
                    bz = clamp(bz + random.nextInt(3) - 1, 1, depth - 2);
                    by = clamp(by + random.nextInt(3) - 1, 1, height - 2);
                }
            }
        }

        private void addTrees(long seed) {
            for (int bx = 4; bx < width - 4; bx += 9) {
                for (int bz = 4; bz < depth - 4; bz += 10) {
                    if (Math.floorMod(bx * 31 + bz * 17 + (int) seed, 4) != 0) continue;
                    if (heights[bx][bz] <= 3 || heights[bx][bz] >= 7) continue;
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

        void save(Path file, double x, double y, double z, double yaw, double pitch,
                  boolean creative, double timeOfDay, int selected, boolean dayCycle)
                throws IOException {
            Path parent = file.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            Path temporary = Files.createTempFile(parent, "zephyr-", ".tmp");
            try {
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                        new GZIPOutputStream(Files.newOutputStream(temporary))))) {
                    out.writeInt(SAVE_MAGIC);
                    out.writeInt(SAVE_VERSION);
                    out.writeInt(width);
                    out.writeInt(height);
                    out.writeInt(depth);
                    out.writeLong(seed);
                    out.writeDouble(x);
                    out.writeDouble(y);
                    out.writeDouble(z);
                    out.writeDouble(yaw);
                    out.writeDouble(pitch);
                    out.writeBoolean(creative);
                    out.writeDouble(timeOfDay);
                    out.writeInt(selected);
                    out.writeBoolean(dayCycle);
                    for (int bx = 0; bx < width; bx++) {
                        for (int by = 0; by < height; by++) {
                            for (int bz = 0; bz < depth; bz++) {
                                out.writeByte(get(bx, by, bz).classicId());
                            }
                        }
                    }
                }
                try {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        }

        private static GameSave load(Path file) throws IOException {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                    new GZIPInputStream(Files.newInputStream(file))))) {
                if (in.readInt() != SAVE_MAGIC) throw new IOException("Not a Zephyr world save");
                int saveVersion = in.readInt();
                if (saveVersion < 1 || saveVersion > SAVE_VERSION) {
                    throw new IOException("Unsupported world save version");
                }
                int width = in.readInt();
                int height = in.readInt();
                int depth = in.readInt();
                long volume = (long) width * height * depth;
                if (width < 1 || width > 128 || height < 1 || height > 64
                        || depth < 1 || depth > 128 || volume > 1_000_000) {
                    throw new IOException("Invalid world dimensions in save");
                }
                long seed = in.readLong();
                double x = in.readDouble();
                double y = in.readDouble();
                double z = in.readDouble();
                double yaw = in.readDouble();
                double pitch = in.readDouble();
                boolean creative = in.readBoolean();
                double timeOfDay = in.readDouble();
                int selected = in.readInt();
                boolean dayCycle = in.readBoolean();
                if (!Double.isFinite(x) || x < 0 || x >= width || !Double.isFinite(z)
                        || z < 0 || z >= depth || !Double.isFinite(y) || y < 0 || y > height - 1.8
                        || !Double.isFinite(yaw) || !Double.isFinite(pitch)
                        || !Double.isFinite(timeOfDay) || timeOfDay < 0 || timeOfDay >= 1
                        || selected < 0 || selected >= 13) {
                    throw new IOException("Invalid player settings in save");
                }
                World world = new World(width, height, depth, seed, false);
                for (int bx = 0; bx < width; bx++) {
                    for (int by = 0; by < height; by++) {
                        for (int bz = 0; bz < depth; bz++) {
                            int id = in.readUnsignedByte();
                            Block block = saveVersion == 1
                                    ? Block.fromLegacySaveId(id) : Block.fromClassicId(id);
                            world.blocks[bx][by][bz] = block;
                            if (block.solid && by > world.heights[bx][bz]) {
                                world.heights[bx][bz] = by;
                            }
                        }
                    }
                }
                if (in.read() != -1) throw new IOException("Unexpected data after world save");
                return new GameSave(world, x, y, z, yaw, pitch, creative, timeOfDay,
                        selected, dayCycle);
            }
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
                if (get(bx, by, bz).solid || get(bx, by, bz) == Block.WATER) {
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

    private static final class GameSave {
        final World world;
        final double x;
        final double y;
        final double z;
        final double yaw;
        final double pitch;
        final boolean creative;
        final double timeOfDay;
        final int selected;
        final boolean dayCycle;

        GameSave(World world, double x, double y, double z, double yaw, double pitch,
                 boolean creative, double timeOfDay, int selected, boolean dayCycle) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
            this.creative = creative;
            this.timeOfDay = timeOfDay;
            this.selected = selected;
            this.dayCycle = dayCycle;
        }

        static GameSave load(Path file) throws IOException {
            return World.load(file);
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

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
