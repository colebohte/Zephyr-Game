package zephyr;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.zip.GZIPInputStream;

final class ClassicClient implements AutoCloseable {
    static final int DEFAULT_PORT = 25565;
    static final int PROTOCOL_VERSION = 7;
    private static final int[] PACKET_SIZES = new int[256];
    private static final int MAX_MAP_VOLUME = 16_777_216;
    private static final CpeExtension[] CLIENT_EXTENSIONS = {
        new CpeExtension("ExtPlayerList", 2),
        new CpeExtension("EnvWeatherType", 1),
        new CpeExtension("HackControl", 1),
        new CpeExtension("BlockPermissions", 1),
        new CpeExtension("EnvColors", 1),
        new CpeExtension("SelectionCuboid", 1),
        new CpeExtension("HeldBlock", 1),
        new CpeExtension("SetHotbar", 1),
        new CpeExtension("TwoWayPing", 1),
        new CpeExtension("LongerMessages", 1),
        new CpeExtension("TextColors", 1),
        new CpeExtension("PlayerClick", 1),
        new CpeExtension("ExtEntityPositions", 1),
        new CpeExtension("ExtEntityTeleport", 1),
        new CpeExtension("BlockDefinitions", 1)
    };

    static {
        setSize(0x00, 131); setSize(0x01, 1); setSize(0x02, 1); setSize(0x03, 1028);
        setSize(0x04, 7); setSize(0x06, 8); setSize(0x07, 74); setSize(0x08, 10);
        setSize(0x09, 7); setSize(0x0A, 5); setSize(0x0B, 4); setSize(0x0C, 2);
        setSize(0x0D, 66); setSize(0x0E, 65); setSize(0x0F, 2);
        setSize(0x10, 67); setSize(0x11, 69); setSize(0x12, 3); setSize(0x13, 2);
        setSize(0x14, 3); setSize(0x15, 134); setSize(0x16, 196); setSize(0x17, 130);
        setSize(0x18, 3); setSize(0x19, 8); setSize(0x1A, 86); setSize(0x1B, 2);
        setSize(0x1C, 4); setSize(0x1D, 66); setSize(0x1E, 69); setSize(0x1F, 2);
        setSize(0x20, 8); setSize(0x21, 138); setSize(0x22, 15); setSize(0x23, 80);
        setSize(0x24, 2); setSize(0x25, 85); setSize(0x26, 1282); setSize(0x27, 6);
        setSize(0x28, 65); setSize(0x29, 6); setSize(0x2A, 7); setSize(0x2B, 4);
        setSize(0x2C, 3); setSize(0x2D, 3); setSize(0x2E, 9); setSize(0x2F, 16);
        setSize(0x30, 36); setSize(0x31, 26); setSize(0x35, 66); setSize(0x36, 11);
        setSize(0x37, 3); setSize(0x38, 10); setSize(0x39, 5); setSize(0x3A, 15);
        setSize(0x3B, 2);
    }

    interface Listener {
        void onStatus(String status);
        void onServerInfo(String name, String motd, int userType);
        void onWorldLoaded(int width, int height, int depth, byte[] blocks);
        void onBlockChanged(int x, int y, int z, int block);
        void onChat(int playerId, String message);
        void onEntityAdded(int id, String name, int x, int y, int z, int yaw, int pitch);
        void onPlayerListEntry(int id, String playerName, String listName, String groupName, int groupRank);
        void onPlayerListRemoved(int id);
        void onWeatherChanged(int weatherType);
        void onEnvironmentColor(int variable, int red, int green, int blue, boolean reset);
        void onSelectionAdded(Selection selection);
        void onSelectionRemoved(int id);
        void onHeldBlock(int blockId, boolean canChange);
        void onHotbarSlot(int slot, int blockId);
        void onTextColor(int code, int red, int green, int blue, int alpha);
        void onHackControl(boolean canFly, boolean canNoclip, boolean canSpeed,
                           boolean canRespawn, boolean canUseThirdPerson, int jumpHeight);
        void onBlockPermissions(int blockId, boolean canPlace, boolean canDelete);
        void onBlockDefined(int blockId, String name, int collideType, int topTexture,
                            int sideTexture, int bottomTexture, boolean blocksLight,
                            int shape, int drawType);
        void onBlockUndefined(int blockId);
        void onEntityMoved(int id, int x, int y, int z, int yaw, int pitch,
                           boolean relative, boolean hasPosition, boolean hasOrientation);
        void onEntityRemoved(int id);
        void onDisconnected(String reason);
    }

    record ServerAddress(String host, int port) { }
    record Selection(int id, String label, int x1, int y1, int z1, int x2, int y2, int z2,
                     int red, int green, int blue, int alpha) { }
    private record CpeExtension(String name, int version) { }

    private final String host;
    private final int port;
    private final String username;
    private final String mppass;
    private final Listener listener;
    private volatile Socket socket;
    private volatile DataOutputStream output;
    private volatile boolean closed;
    private int serverExtensionsRemaining;
    private boolean serverExtInfoReceived;
    private boolean clientExtensionsSent;
    private boolean serverSupportsLongerMessages;
    private boolean serverSupportsPlayerClick;
    private boolean serverSupportsHeldBlock;
    private boolean serverSupportsExtEntityPositions;
    private boolean serverSupportsExtEntityTeleport;
    private boolean serverSupportsBlockDefinitions;
    private ByteArrayOutputStream compressedMap;

    private ClassicClient(String host, int port, String username, String mppass, Listener listener) {
        this.host = host;
        this.port = port;
        this.username = username;
        this.mppass = mppass;
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    static ClassicClient connect(String address, String username, String mppass, Listener listener)
            throws IllegalArgumentException {
        ServerAddress server = parseAddress(address);
        String player = Objects.requireNonNull(username, "username").trim();
        if (player.isEmpty()) throw new IllegalArgumentException("Username cannot be empty");
        ClassicClient client = new ClassicClient(server.host, server.port, player,
                mppass == null ? "" : mppass, listener);
        Thread worker = new Thread(client::run, "Zephyr-Classic-Connection");
        worker.setDaemon(true);
        worker.start();
        return client;
    }

    static ServerAddress parseAddress(String address) {
        if (address == null || address.isBlank()) throw new IllegalArgumentException("Server address is empty");
        String value = address.trim();
        if (value.startsWith("classicube://")) {
            URI uri = URI.create(value);
            if (uri.getHost() == null || uri.getRawPath() != null && !uri.getRawPath().isEmpty()) {
                throw new IllegalArgumentException("Use classicube://host[:port]");
            }
            return new ServerAddress(uri.getHost(), uri.getPort() < 0 ? DEFAULT_PORT : uri.getPort());
        }
        String host;
        int port = DEFAULT_PORT;
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            if (end < 0) throw new IllegalArgumentException("Invalid bracketed IPv6 server address");
            host = value.substring(1, end);
            if (end + 1 < value.length()) {
                if (value.charAt(end + 1) != ':') throw new IllegalArgumentException("Invalid server address");
                port = parsePort(value.substring(end + 2));
            }
        } else {
            int colon = value.lastIndexOf(':');
            if (colon >= 0 && value.indexOf(':') == colon) {
                host = value.substring(0, colon);
                port = parsePort(value.substring(colon + 1));
            } else {
                host = value;
            }
        }
        if (host.isBlank()) throw new IllegalArgumentException("Server host cannot be empty");
        return new ServerAddress(host, port);
    }

    private static int parsePort(String text) {
        try {
            int port = Integer.parseInt(text);
            if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be 1–65535");
            return port;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid server port: " + text, e);
        }
    }

    static byte[] buildLogin(String username, String mppass) {
        byte[] packet = new byte[131];
        packet[0] = 0;
        packet[1] = PROTOCOL_VERSION;
        writeString(packet, 2, username);
        writeString(packet, 66, mppass);
        packet[130] = 0x42;
        return packet;
    }

    static byte[] buildCpeExtInfo(String appName, int extensionCount) {
        byte[] packet = new byte[67];
        packet[0] = 0x10;
        writeString(packet, 1, appName);
        putU16(packet, 65, extensionCount);
        return packet;
    }

    static byte[] buildCpeExtEntry(String extensionName, int version) {
        byte[] packet = new byte[69];
        packet[0] = 0x11;
        writeString(packet, 1, extensionName);
        ByteBuffer.wrap(packet, 65, 4).order(ByteOrder.BIG_ENDIAN).putInt(version);
        return packet;
    }

    static int packetSize(int opcode) {
        if (opcode < 0 || opcode >= PACKET_SIZES.length || PACKET_SIZES[opcode] == 0) {
            throw new IllegalArgumentException(String.format("Unknown Classic/CPE packet 0x%02X", opcode));
        }
        return PACKET_SIZES[opcode];
    }

    private static void setSize(int opcode, int size) {
        PACKET_SIZES[opcode] = size;
    }

    private static void writeString(byte[] packet, int offset, String value) {
        byte[] encoded = value.replace('&', '%').getBytes(StandardCharsets.ISO_8859_1);
        int length = Math.min(64, encoded.length);
        Arrays.fill(packet, offset, offset + 64, (byte) ' ');
        System.arraycopy(encoded, 0, packet, offset, length);
    }

    private static void putU16(byte[] packet, int offset, int value) {
        packet[offset] = (byte) (value >>> 8);
        packet[offset + 1] = (byte) value;
    }

    private static int u16(byte[] packet, int offset) {
        return (packet[offset] & 0xFF) << 8 | packet[offset + 1] & 0xFF;
    }

    private static int s16(byte[] packet, int offset) {
        return (short) u16(packet, offset);
    }

    private static int u32(byte[] packet, int offset) {
        return (packet[offset] & 0xFF) << 24 | (packet[offset + 1] & 0xFF) << 16
                | (packet[offset + 2] & 0xFF) << 8 | packet[offset + 3] & 0xFF;
    }

    static byte[][] buildChatPackets(String message, boolean supportsLongerMessages) {
        byte[] text = Objects.requireNonNull(message, "message").replace('&', '%')
                .getBytes(StandardCharsets.ISO_8859_1);
        if (text.length == 0) return new byte[0][];
        List<byte[]> packets = new ArrayList<>((text.length + 63) / 64);
        for (int offset = 0; offset < text.length; offset += 64) {
            int length = Math.min(64, text.length - offset);
            byte[] packet = new byte[66];
            packet[0] = 0x0D;
            packet[1] = (byte) (supportsLongerMessages
                    ? offset + length < text.length ? 1 : 0 : 0xFF);
            System.arraycopy(text, offset, packet, 2, length);
            Arrays.fill(packet, 2 + length, packet.length, (byte) ' ');
            packets.add(packet);
        }
        return packets.toArray(byte[][]::new);
    }

    private static String readString(byte[] packet, int offset, int length) {
        int end = offset + length;
        while (end > offset && (packet[end - 1] == 0 || packet[end - 1] == ' ')) end--;
        return new String(packet, offset, end - offset, StandardCharsets.ISO_8859_1)
                .replace('%', '&');
    }

    static byte[] readPacket(DataInputStream input) throws IOException {
        return readPacket(input, false);
    }

    private static byte[] readPacket(DataInputStream input, boolean extendedEntityPositions)
            throws IOException {
        int opcode = input.read();
        if (opcode < 0) throw new EOFException("Server closed the connection");
        int size = packetSize(opcode);
        if (extendedEntityPositions
                && (opcode == 0x07 || opcode == 0x08 || opcode == 0x36)) size += 6;
        byte[] packet = new byte[size];
        packet[0] = (byte) opcode;
        input.readFully(packet, 1, size - 1);
        return packet;
    }

    private void run() {
        try (Socket connection = new Socket()) {
            socket = connection;
            connection.connect(new InetSocketAddress(host, port), 15_000);
            connection.setTcpNoDelay(true);
            connection.setSoTimeout(60_000);
            DataInputStream input = new DataInputStream(connection.getInputStream());
            output = new DataOutputStream(connection.getOutputStream());
            send(buildLogin(username, mppass));
            listener.onStatus("Connected; waiting for server handshake");
            while (!closed) handle(readPacket(input, serverSupportsExtEntityPositions));
        } catch (IOException | IllegalArgumentException e) {
            if (!closed) listener.onDisconnected(e.getMessage() == null ? "Connection failed" : e.getMessage());
        } finally {
            closed = true;
            output = null;
            socket = null;
        }
    }

    private void handle(byte[] packet) throws IOException {
        int opcode = packet[0] & 0xFF;
        switch (opcode) {
            case 0x00 -> listener.onServerInfo(
                    readString(packet, 2, 64), readString(packet, 66, 64), packet[130] & 0xFF);
            case 0x01 -> { }
            case 0x02 -> {
                compressedMap = new ByteArrayOutputStream();
                listener.onStatus("Receiving world map");
            }
            case 0x03 -> {
                if (compressedMap == null) compressedMap = new ByteArrayOutputStream();
                int length = u16(packet, 1);
                if (length > 1024) throw new IOException("Invalid map chunk length");
                compressedMap.write(packet, 3, length);
            }
            case 0x04 -> loadWorld(packet);
            case 0x06 -> listener.onBlockChanged(u16(packet, 1), u16(packet, 3),
                    u16(packet, 5), packet[7] & 0xFF);
            case 0x07 -> {
                boolean extended = serverSupportsExtEntityPositions;
                listener.onEntityAdded(packet[1] & 0xFF, readString(packet, 2, 64),
                        extended ? u32(packet, 66) : u16(packet, 66),
                        extended ? u32(packet, 70) : u16(packet, 68),
                        extended ? u32(packet, 74) : u16(packet, 70),
                        packet[extended ? 78 : 72] & 0xFF,
                        packet[extended ? 79 : 73] & 0xFF);
            }
            case 0x08 -> {
                boolean extended = serverSupportsExtEntityPositions;
                listener.onEntityMoved(packet[1] & 0xFF,
                        extended ? u32(packet, 2) : u16(packet, 2),
                        extended ? u32(packet, 6) : u16(packet, 4),
                        extended ? u32(packet, 10) : u16(packet, 6),
                        packet[extended ? 14 : 8] & 0xFF,
                        packet[extended ? 15 : 9] & 0xFF, false, true, true);
            }
            case 0x36 -> {
                if (!serverSupportsExtEntityTeleport) break;
                boolean extended = serverSupportsExtEntityPositions;
                int flags = packet[2] & 0xFF;
                int yawOffset = extended ? 15 : 9;
                listener.onEntityMoved(packet[1] & 0xFF,
                        extended ? u32(packet, 3) : u16(packet, 3),
                        extended ? u32(packet, 7) : u16(packet, 5),
                        extended ? u32(packet, 11) : u16(packet, 7),
                        packet[yawOffset] & 0xFF, packet[yawOffset + 1] & 0xFF,
                        (flags & 0x06) >= 0x04, (flags & 0x01) != 0, (flags & 0x10) != 0);
            }
            case 0x09 -> listener.onEntityMoved(packet[1] & 0xFF,
                    packet[2], packet[3], packet[4], packet[5] & 0xFF, packet[6] & 0xFF,
                    true, true, true);
            case 0x0A -> listener.onEntityMoved(packet[1] & 0xFF,
                    packet[2], packet[3], packet[4], 0, 0, true, true, false);
            case 0x0B -> listener.onEntityMoved(packet[1] & 0xFF, 0, 0, 0,
                    packet[2] & 0xFF, packet[3] & 0xFF, false, false, true);
            case 0x0C -> listener.onEntityRemoved(packet[1] & 0xFF);
            case 0x0D -> listener.onChat(packet[1], readString(packet, 2, 64));
            case 0x0E -> throw new IOException(readString(packet, 1, 64));
            case 0x0F -> listener.onStatus("Server permission level: " + (packet[1] & 0xFF));
            case 0x10 -> {
                String serverName = readString(packet, 1, 64);
                serverExtensionsRemaining += u16(packet, 65);
                serverExtInfoReceived = true;
                listener.onStatus("CPE negotiation started with " + serverName);
                sendClientExtensionsIfReady();
            }
            case 0x11 -> {
                String extensionName = readString(packet, 1, 64);
                if (extensionName.equalsIgnoreCase("LongerMessages") && u32(packet, 65) >= 1) {
                    serverSupportsLongerMessages = true;
                }
                if (extensionName.equalsIgnoreCase("PlayerClick") && u32(packet, 65) >= 1) {
                    serverSupportsPlayerClick = true;
                }
                if (extensionName.equalsIgnoreCase("ExtEntityPositions") && u32(packet, 65) >= 1) {
                    serverSupportsExtEntityPositions = true;
                }
                if (extensionName.equalsIgnoreCase("ExtEntityTeleport") && u32(packet, 65) >= 1) {
                    serverSupportsExtEntityTeleport = true;
                }
                if (extensionName.equalsIgnoreCase("BlockDefinitions") && u32(packet, 65) >= 1) {
                    serverSupportsBlockDefinitions = true;
                }
                if (extensionName.equalsIgnoreCase("HeldBlock") && u32(packet, 65) >= 1) {
                    serverSupportsHeldBlock = true;
                }
                serverExtensionsRemaining--;
                sendClientExtensionsIfReady();
            }
            case 0x14 -> listener.onHeldBlock(packet[1] & 0xFF, packet[2] != 0);
            case 0x16 -> listener.onPlayerListEntry(u16(packet, 1),
                    readString(packet, 3, 64), readString(packet, 67, 64),
                    readString(packet, 131, 64), packet[195] & 0xFF);
            case 0x18 -> listener.onPlayerListRemoved(u16(packet, 1));
            case 0x19 -> {
                int variable = packet[1] & 0xFF;
                if (variable < 8) {
                    boolean reset = packet[2] != 0 || packet[4] != 0 || packet[6] != 0;
                    listener.onEnvironmentColor(variable, packet[3] & 0xFF,
                            packet[5] & 0xFF, packet[7] & 0xFF, reset);
                }
            }
            case 0x1A -> listener.onSelectionAdded(new Selection(packet[1] & 0xFF,
                    readString(packet, 2, 64), s16(packet, 66), s16(packet, 68), s16(packet, 70),
                    s16(packet, 72), s16(packet, 74), s16(packet, 76),
                    packet[79] & 0xFF, packet[81] & 0xFF, packet[83] & 0xFF, packet[85] & 0xFF));
            case 0x1B -> listener.onSelectionRemoved(packet[1] & 0xFF);
            case 0x1F -> {
                int weather = packet[1] & 0xFF;
                if (weather > 2) throw new IOException("Server sent an unsupported weather type: " + weather);
                listener.onWeatherChanged(weather);
            }
            case 0x20 -> listener.onHackControl(packet[1] != 0, packet[2] != 0,
                    packet[3] != 0, packet[4] != 0, packet[5] != 0, u16(packet, 6));
            case 0x23 -> {
                if (serverSupportsBlockDefinitions) {
                    listener.onBlockDefined(packet[1] & 0xFF, readString(packet, 2, 64),
                            packet[66] & 0xFF, packet[68] & 0xFF, packet[69] & 0xFF,
                            packet[70] & 0xFF, packet[71] == 0,
                            packet[74] & 0xFF, packet[75] & 0xFF);
                }
            }
            case 0x24 -> {
                if (serverSupportsBlockDefinitions) listener.onBlockUndefined(packet[1] & 0xFF);
            }
            case 0x2D -> listener.onHotbarSlot(packet[2] & 0xFF, packet[1] & 0xFF);
            case 0x27 -> {
                int code = packet[5] & 0xFF;
                if (code != 0 && code != ' ' && code != '%' && code != '&') {
                    listener.onTextColor(code, packet[1] & 0xFF, packet[2] & 0xFF,
                            packet[3] & 0xFF, packet[4] & 0xFF);
                }
            }
            case 0x2B -> {
                if (packet[1] != 0) send(new byte[]{0x2B, 1, packet[2], packet[3]});
            }
            case 0x1C -> listener.onBlockPermissions(
                    packet[1] & 0xFF, packet[2] != 0, packet[3] != 0);
            default -> { }
        }
    }

    private void sendClientExtensionsIfReady() throws IOException {
        if (!serverExtInfoReceived || serverExtensionsRemaining != 0 || clientExtensionsSent) return;
        send(buildCpeExtInfo("Zephyr", CLIENT_EXTENSIONS.length));
        for (CpeExtension extension : CLIENT_EXTENSIONS) {
            send(buildCpeExtEntry(extension.name, extension.version));
        }
        clientExtensionsSent = true;
        listener.onStatus("CPE negotiation complete");
    }

    private void loadWorld(byte[] packet) throws IOException {
        int width = u16(packet, 1);
        int height = u16(packet, 3);
        int depth = u16(packet, 5);
        long volume = (long) width * height * depth;
        if (width == 0 || height == 0 || depth == 0 || volume > MAX_MAP_VOLUME) {
            throw new IOException("Server map dimensions are invalid or too large");
        }
        if (compressedMap == null) throw new IOException("Server finalized a map before sending map data");
        byte[] blocks;
        try (DataInputStream map = new DataInputStream(new GZIPInputStream(
                new ByteArrayInputStream(compressedMap.toByteArray())))) {
            int declaredVolume = map.readInt();
            if (declaredVolume != volume) throw new IOException("Compressed map volume does not match dimensions");
            blocks = new byte[declaredVolume];
            map.readFully(blocks);
            if (map.read() != -1) throw new IOException("Unexpected data after compressed map blocks");
        } finally {
            compressedMap = null;
        }
        listener.onWorldLoaded(width, height, depth, blocks);
        listener.onStatus("World loaded: " + width + " × " + height + " × " + depth);
    }

    void sendChat(String message) throws IOException {
        for (byte[] packet : buildChatPackets(message, serverSupportsLongerMessages)) send(packet);
    }

    void sendPlayerClick(int button, boolean pressed, double yaw, double pitch, int targetId,
                         int x, int y, int z, int face) throws IOException {
        if (!serverSupportsPlayerClick) return;
        if (button < 0 || button > 2 || targetId < 0 || targetId > 255
                || x < 0 || x > 65535 || y < 0 || y > 65535 || z < 0 || z > 65535
                || face < 0 || face > 255) {
            throw new IllegalArgumentException("Invalid PlayerClick button, target, coordinates, or face");
        }
        byte[] packet = new byte[15];
        packet[0] = 0x22;
        packet[1] = (byte) button;
        packet[2] = (byte) (pressed ? 0 : 1);
        putU16(packet, 3, (int) (yaw * 65536.0 / (Math.PI * 2.0)));
        putU16(packet, 5, (int) (pitch * 65536.0 / (Math.PI * 2.0)));
        packet[7] = (byte) targetId;
        putU16(packet, 8, x);
        putU16(packet, 10, y);
        putU16(packet, 12, z);
        packet[14] = (byte) face;
        send(packet);
    }

    void sendBlockChange(int x, int y, int z, boolean place, int block) throws IOException {
        if ((x | y | z) < 0 || x > 65535 || y > 65535 || z > 65535) {
            throw new IllegalArgumentException("Block coordinates are outside the Classic protocol range");
        }
        byte[] packet = new byte[9];
        packet[0] = 0x05;
        putU16(packet, 1, x);
        putU16(packet, 3, y);
        putU16(packet, 5, z);
        packet[7] = (byte) (place ? 1 : 0);
        packet[8] = (byte) block;
        send(packet);
    }

    void sendPosition(double x, double y, double z, double yaw, double pitch, int heldBlockId)
            throws IOException {
        ByteBuffer packet = ByteBuffer.allocate(serverSupportsExtEntityPositions ? 16 : 10)
                .order(ByteOrder.BIG_ENDIAN)
                .put((byte) 0x08).put((byte) (serverSupportsHeldBlock ? heldBlockId : 0xFF));
        int fixedX = (int) (x * 32);
        int fixedY = (int) (y * 32) + 51;
        int fixedZ = (int) (z * 32);
        if (serverSupportsExtEntityPositions) {
            packet.putInt(fixedX).putInt(fixedY).putInt(fixedZ);
        } else {
            packet.putShort((short) fixedX).putShort((short) fixedY).putShort((short) fixedZ);
        }
        packet.put((byte) ((int) (yaw * 256.0 / 360.0) & 0xFF))
                .put((byte) ((int) (pitch * 256.0 / 360.0) & 0xFF));
        send(packet.array());
    }

    private synchronized void send(byte[] packet) throws IOException {
        DataOutputStream stream = output;
        if (closed || stream == null) throw new IOException("Not connected to a server");
        stream.write(packet);
        stream.flush();
    }

    @Override public void close() {
        closed = true;
        Socket current = socket;
        if (current != null) {
            try {
                current.close();
            } catch (IOException e) {
                listener.onDisconnected("Error closing connection: " + e.getMessage());
            }
        }
    }
}
