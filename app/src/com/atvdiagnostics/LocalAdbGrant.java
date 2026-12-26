package com.atvdiagnostics;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.Base64;

/** One-shot legacy TCP ADB client for the local log permission setup. */
final class LocalAdbGrant {
    private static final int PORT = 5555;
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f;
    private static final int OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;
    private static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_PUBLIC_KEY = 3;
    private static final int VERSION = 0x01000000, PAYLOAD_SIZE = 4096, STREAM = 1;
    private static final int MAX_MESSAGE = 1024 * 1024, MAX_SHELL_OUTPUT = 64 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 2000, IO_TIMEOUT_MS = 5000;
    private static final int APPROVAL_TIMEOUT_MS = 60000;
    private static final byte[] EMPTY = new byte[0];
    private static final byte[] SHA1_DIGEST_INFO = {
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02,
        0x1a, 0x05, 0x00, 0x04, 0x14
    };
    private static final String COMMAND = "shell:pm grant com.atvdiagnostics android.permission.READ_LOGS";

    private Socket active;
    private boolean canceled;

    void grant() throws IOException, GeneralSecurityException {
        try (Socket connection = new Socket()) {
            synchronized (this) {
                if (canceled) throw new IOException("Authorization canceled");
                active = connection;
            }
            // The only destination is this device's IPv4 loopback, with no DNS lookup.
            InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
            connection.connect(new InetSocketAddress(loopback, PORT), CONNECT_TIMEOUT_MS);
            grantOnConnection(connection);
        } finally {
            synchronized (this) { active = null; }
        }
    }

    synchronized void cancel() {
        canceled = true;
        if (active != null) {
            try { active.close(); } catch (IOException ignored) { }
        }
    }

    // Also exercised against an isolated protocol fixture in host tests.
    static void grantOnConnection(Socket connection) throws IOException, GeneralSecurityException {
        connection.setSoTimeout(IO_TIMEOUT_MS);
        DataInputStream input = new DataInputStream(connection.getInputStream());
        OutputStream output = connection.getOutputStream();
        send(output, CNXN, VERSION, PAYLOAD_SIZE, terminated("host::"));
        Packet reply = receive(input);
        if (reply.command == AUTH) {
            requireToken(reply);
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4));
            KeyPair key = generator.generateKeyPair();
            send(output, AUTH, AUTH_SIGNATURE, 0, signToken(key, reply.data));
            reply = receive(input);
            if (reply.command == AUTH) {
                requireToken(reply);
                connection.setSoTimeout(APPROVAL_TIMEOUT_MS);
                send(output, AUTH, AUTH_PUBLIC_KEY, 0, publicKey((RSAPublicKey) key.getPublic()));
                reply = receive(input);
            }
        }
        if (reply.command != CNXN) throw new IOException("ADB connection not authorized");

        connection.setSoTimeout(IO_TIMEOUT_MS);
        send(output, OPEN, STREAM, 0, terminated(COMMAND));
        reply = receive(input);
        if (reply.command != OKAY || reply.arg0 == 0 || reply.arg1 != STREAM)
            throw new IOException("ADB shell unavailable");
        int remote = reply.arg0;
        int received = 0;
        while (true) {
            reply = receive(input);
            if (reply.arg0 != remote || reply.arg1 != STREAM)
                throw new IOException("Unexpected ADB stream");
            if (reply.command == CLSE) {
                send(output, CLSE, STREAM, remote, EMPTY);
                return;
            }
            if (reply.command != WRTE) throw new IOException("Unexpected ADB data");
            received += reply.data.length;
            if (received > MAX_SHELL_OUTPUT) throw new IOException("ADB shell output exceeds limit");
            // The app checks READ_LOGS itself after command completion; shell text is discarded.
            send(output, OKAY, STREAM, remote, EMPTY);
        }
    }

    private static void requireToken(Packet packet) throws IOException {
        if (packet.arg0 != AUTH_TOKEN || packet.arg1 != 0 || packet.data.length != 20)
            throw new IOException("Invalid ADB authentication challenge");
    }

    private static byte[] signToken(KeyPair key, byte[] token) throws GeneralSecurityException {
        // The ADB challenge is already a SHA-1 digest for the RSA PKCS#1 v1.5 signature.
        Signature signature = Signature.getInstance("NONEwithRSA");
        signature.initSign(key.getPrivate());
        signature.update(SHA1_DIGEST_INFO);
        signature.update(token);
        return signature.sign();
    }

    private static byte[] publicKey(RSAPublicKey key) {
        // Android's ADB RSA key wire format uses 64 little-endian words and Montgomery values.
        BigInteger modulus = key.getModulus();
        BigInteger base = BigInteger.ONE.shiftLeft(32);
        ByteBuffer encoded = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        encoded.putInt(64);
        encoded.putInt(base.subtract(modulus.modInverse(base)).intValue());
        putLittleEndian(encoded, modulus, 256);
        putLittleEndian(encoded, BigInteger.ONE.shiftLeft(4096).mod(modulus), 256);
        encoded.putInt(key.getPublicExponent().intValue());
        return terminated(Base64.getEncoder().encodeToString(encoded.array()) + " ATV-Diagnostics@localhost");
    }

    private static void putLittleEndian(ByteBuffer buffer, BigInteger value, int size) {
        byte[] bigEndian = value.toByteArray();
        for (int i = 0; i < size; i++) {
            int index = bigEndian.length - 1 - i;
            buffer.put(index >= 0 ? bigEndian[index] : (byte) 0);
        }
    }

    private static byte[] terminated(String value) {
        return (value + '\0').getBytes(StandardCharsets.UTF_8);
    }

    private static int checksum(byte[] data) {
        int sum = 0;
        for (byte value : data) sum += value & 0xff;
        return sum;
    }

    private static void send(OutputStream output, int command, int arg0, int arg1, byte[] data) throws IOException {
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(command).putInt(arg0).putInt(arg1).putInt(data.length)
            .putInt(checksum(data)).putInt(command ^ -1);
        output.write(header.array());
        output.write(data);
        output.flush();
    }

    private static Packet receive(DataInputStream input) throws IOException {
        byte[] header = new byte[24];
        input.readFully(header);
        ByteBuffer fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = fields.getInt(), arg0 = fields.getInt(), arg1 = fields.getInt();
        int size = fields.getInt(), expectedChecksum = fields.getInt(), magic = fields.getInt();
        if (magic != (command ^ -1) || size < 0 || size > MAX_MESSAGE)
            throw new IOException("Invalid ADB packet");
        byte[] data = new byte[size];
        input.readFully(data);
        if (checksum(data) != expectedChecksum) throw new IOException("Invalid ADB checksum");
        return new Packet(command, arg0, arg1, data);
    }

    private static final class Packet {
        final int command, arg0, arg1;
        final byte[] data;

        Packet(int command, int arg0, int arg1, byte[] data) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }
}
