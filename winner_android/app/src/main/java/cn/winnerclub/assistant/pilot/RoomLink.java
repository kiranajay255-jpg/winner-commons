package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Session-only transport. Each invitation authenticates one connection, never an admin vault. */
public final class RoomLink implements Closeable {
    static final int PORT = 18464, LIMIT = 1024 * 1024;
    static final String PREFIX = "winnerroom://join/";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Socket socket;
    private final DataInputStream input;
    private final DataOutputStream output;
    private final SecretKeySpec tx, rx;
    private long sent, received;
    final String check;

    static String key() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return hex(bytes);
    }

    static String hex(byte[] data) {
        StringBuilder out = new StringBuilder();
        for (byte b : data) out.append(Integer.toHexString(256 + (b & 255)).substring(1));
        return out.toString();
    }

    static String[] parse(String code) throws IOException {
        if (code == null || !code.startsWith(PREFIX)) throw new IOException();
        String[] fields = code.substring(PREFIX.length()).split("/", -1);
        if (fields.length != 2 || !fields[1].matches("[0-9a-f]{64}")) throw new IOException();
        String[] octets = fields[0].split("\\.", -1);
        if (octets.length != 4) throw new IOException();
        for (String n: octets) if (!n.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(n)>255) throw new IOException();
        if (!InetAddress.getByName(fields[0]).isSiteLocalAddress()) throw new IOException();
        return fields;
    }

    RoomLink(Socket connection, String key, boolean host) throws Exception {
        socket = connection;
        socket.setSoTimeout(10000);
        input = new DataInputStream(socket.getInputStream());
        output = new DataOutputStream(socket.getOutputStream());
        byte[] local = new byte[32], peer = new byte[32];
        RANDOM.nextBytes(local);
        output.write(local);
        output.flush();
        input.readFully(peer);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));
        byte[][] keys = new byte[3][];
        for (int i=0;i<3;i++) {
            mac.update((byte)i);
            mac.update(host ? peer : local);
            keys[i] = mac.doFinal(host ? local : peer);
        }
        tx = new SecretKeySpec(keys[host ? 1 : 0],"AES");
        rx = new SecretKeySpec(keys[host ? 0 : 1],"AES");
        check = hex(Arrays.copyOf(keys[2],3));
        socket.setSoTimeout(240000);
    }

    private static Cipher cipher(int mode, SecretKeySpec key, long counter) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,key,new GCMParameterSpec(128,ByteBuffer.allocate(12).putInt(0).putLong(counter).array()));
        return c;
    }

    synchronized void send(String message) throws Exception {
        byte[] plain = message.getBytes(StandardCharsets.UTF_8);
        if (plain.length > LIMIT-16) throw new IOException();
        byte[] sealed = cipher(Cipher.ENCRYPT_MODE,tx,sent++).doFinal(plain);
        output.writeInt(sealed.length);
        output.write(sealed);
        output.flush();
    }

    String read() throws Exception {
        int length = input.readInt();
        if (length < 16 || length > LIMIT) throw new IOException();
        byte[] sealed = new byte[length];
        input.readFully(sealed);
        return new String(cipher(Cipher.DECRYPT_MODE,rx,received++).doFinal(sealed),StandardCharsets.UTF_8);
    }

    public void close() { try { socket.close(); } catch (IOException ignored) {} }
}
