package com.atvdiagnostics;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Isolated ADB protocol fixtures. No real device or shell is used. */
public final class LocalAdbGrantTest {
    private static final byte[] EMPTY = new byte[0];
    private static final String COMMAND = "shell:pm grant com.atvdiagnostics android.permission.READ_LOGS\0";
    private static final byte[] DIGEST_INFO = {
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02,
        0x1a, 0x05, 0x00, 0x04, 0x14
    };

    public static void main(String[] args) throws Exception {
        exercise(false, (input, output) -> {
            expect(read(input), "CNXN", 0x01000000, 4096);
            connected(output);
            completeCommand(input, output);
        });
        exercise(false, (input, output) -> {
            authenticate(input, output);
            connected(output);
            completeCommand(input, output);
        });
        exercise(true, (input, output) -> {
            authenticate(input, output);
            send(output, "AUTH", 1, 0, new byte[20]);
        });
        exercise(true, (input, output) -> {
            expect(read(input), "CNXN", 0x01000000, 4096);
            connected(output);
            expectCommand(read(input));
            send(output, "CLSE", 0, 1, EMPTY);
        });
        exercise(true, (input, output) -> {
            expect(read(input), "CNXN", 0x01000000, 4096);
            byte[] header = header("CNXN", 0x01000000, 4096, 1, 0);
            output.write(header);
            output.write(7); // Intentionally mismatched checksum.
            output.flush();
        });
        System.out.println("Local ADB transport, RSA challenge, fixed grant command and failure cases passed");
    }

    private static void authenticate(DataInputStream input, OutputStream output) throws Exception {
        expect(read(input), "CNXN", 0x01000000, 4096);
        byte[] challenge = new byte[20];
        for (int i = 0; i < challenge.length; i++) challenge[i] = (byte) (i + 1);
        send(output, "AUTH", 1, 0, challenge);
        Frame signature = read(input);
        expect(signature, "AUTH", 2, 0);
        equal(256, signature.data.length);

        byte[] secondChallenge = new byte[20];
        Arrays.fill(secondChallenge, (byte) 0x42);
        send(output, "AUTH", 1, 0, secondChallenge);
        Frame key = read(input);
        expect(key, "AUTH", 3, 0);
        String publicText = new String(key.data, StandardCharsets.UTF_8);
        if (!publicText.endsWith(" ATV-Diagnostics@localhost\0"))
            throw new AssertionError("Unexpected public key comment or termination");
        byte[] encoded = Base64.getDecoder().decode(publicText.split(" ", 2)[0]);
        equal(524, encoded.length);
        ByteBuffer fields = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN);
        equal(64, fields.getInt());
        BigInteger n0inv = BigInteger.valueOf(Integer.toUnsignedLong(fields.getInt()));
        byte[] modulusBytes = new byte[256], rrBytes = new byte[256];
        fields.get(modulusBytes).get(rrBytes);
        BigInteger modulus = littleEndian(modulusBytes);
        BigInteger rr = littleEndian(rrBytes);
        equal(2048, modulus.bitLength());
        equal(BigInteger.ONE.shiftLeft(4096).mod(modulus), rr);
        BigInteger base = BigInteger.ONE.shiftLeft(32);
        equal(base.subtract(modulus.modInverse(base)), n0inv);
        BigInteger exponent = BigInteger.valueOf(fields.getInt());
        equal(BigInteger.valueOf(65537), exponent);
        Signature verifier = Signature.getInstance("NONEwithRSA");
        verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent)));
        verifier.update(DIGEST_INFO);
        verifier.update(challenge);
        equal(true, verifier.verify(signature.data));
    }

    private static void connected(OutputStream output) throws IOException {
        send(output, "CNXN", 0x01000000, 4096, "device::\0".getBytes(StandardCharsets.UTF_8));
    }

    private static void expectCommand(Frame command) {
        expect(command, "OPEN", 1, 0);
        equal(COMMAND, new String(command.data, StandardCharsets.UTF_8));
    }

    private static void completeCommand(DataInputStream input, OutputStream output) throws Exception {
        expectCommand(read(input));
        send(output, "OKAY", 11, 1, EMPTY);
        send(output, "WRTE", 11, 1, "fixture output".getBytes(StandardCharsets.UTF_8));
        expect(read(input), "OKAY", 1, 11);
        send(output, "CLSE", 11, 1, EMPTY);
        expect(read(input), "CLSE", 1, 11);
    }

    private interface Scenario {
        void run(DataInputStream input, OutputStream output) throws Exception;
    }

    private static void exercise(boolean expectedFailure, Scenario scenario) throws Exception {
        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 1, loopback)) {
            server.setSoTimeout(5000);
            Future<?> finished = worker.submit(() -> {
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(5000);
                    scenario.run(new DataInputStream(peer.getInputStream()), peer.getOutputStream());
                }
                return null;
            });
            try (Socket client = new Socket(loopback, server.getLocalPort())) {
                boolean failed = false;
                try { LocalAdbGrant.grantOnConnection(client); }
                catch (IOException failure) { failed = true; }
                equal(expectedFailure, failed);
            }
            finished.get(10, TimeUnit.SECONDS);
        } finally { worker.shutdownNow(); }
    }

    private static BigInteger littleEndian(byte[] bytes) {
        byte[] reversed = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) reversed[i] = bytes[bytes.length - 1 - i];
        return new BigInteger(1, reversed);
    }

    private static int sum(byte[] bytes) {
        int sum = 0;
        for (byte value : bytes) sum += Byte.toUnsignedInt(value);
        return sum;
    }

    private static byte[] header(String command, int arg0, int arg1, int size, int checksum) {
        ByteBuffer fields = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        fields.put(command.getBytes(StandardCharsets.US_ASCII));
        fields.putInt(arg0).putInt(arg1).putInt(size).putInt(checksum).putInt(fields.getInt(0) ^ -1);
        return fields.array();
    }

    private static void send(OutputStream output, String command, int arg0, int arg1, byte[] data) throws IOException {
        output.write(header(command, arg0, arg1, data.length, sum(data)));
        output.write(data);
        output.flush();
    }

    private static Frame read(DataInputStream input) throws IOException {
        byte[] header = new byte[24];
        input.readFully(header);
        ByteBuffer buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = buffer.getInt(), arg0 = buffer.getInt(), arg1 = buffer.getInt(), size = buffer.getInt();
        int checksum = buffer.getInt();
        equal(command ^ -1, buffer.getInt());
        byte[] data = new byte[size];
        input.readFully(data);
        equal(checksum, sum(data));
        return new Frame(new String(header, 0, 4, StandardCharsets.US_ASCII), arg0, arg1, data);
    }

    private static final class Frame {
        final String command;
        final int arg0, arg1;
        final byte[] data;

        Frame(String command, int arg0, int arg1, byte[] data) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }

    private static void expect(Frame frame, String command, int arg0, int arg1) {
        equal(command, frame.command);
        equal(arg0, frame.arg0);
        equal(arg1, frame.arg1);
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }
}
