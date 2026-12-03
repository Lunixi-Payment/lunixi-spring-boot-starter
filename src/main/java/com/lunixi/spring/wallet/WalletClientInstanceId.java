package com.lunixi.spring.wallet;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;
import com.lunixi.sdk.wallet.WalletRoutes;

/**
 * This installation's stable {@code clientInstanceId} for wallet customer sessions. A configured id
 * ({@code lunixi.wallet.customer-session.client-instance-id}) wins. Otherwise a random id (32 hex characters) is
 * created once in {@code client-instance-id-file}; concurrent first starts agree on one id (the file is created
 * exclusively and written and read under a file lock). It is never derived from the host name or domain: sessions and
 * revokes stay bound to it. Several instances behind one deployment must share one configured id.
 */
public final class WalletClientInstanceId {

    private static final Pattern GENERATED = Pattern.compile("^[a-f0-9]{32}$");
    private static final int WAIT_ATTEMPTS = 40;
    private static final long WAIT_STEP_MILLIS = 50;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String configured;
    private final Path file;
    private String resolved;

    /**
     * @param configured the configured id, or {@code null} / blank to use the file
     * @param file       where a generated id is kept
     */
    public WalletClientInstanceId(String configured, Path file) {
        this.configured = configured == null ? "" : configured.trim();
        this.file = Objects.requireNonNull(file, "file");
        if (!this.configured.isEmpty() && !WalletRoutes.CLIENT_INSTANCE_ID_PATTERN.matcher(this.configured).matches()) {
            throw new IllegalArgumentException("lunixi.wallet.customer-session.client-instance-id must be 8-128 characters of [A-Za-z0-9._:-], starting with a letter or digit.");
        }
    }

    /**
     * @return the id, created on first use when none is configured
     * @throws UncheckedIOException when the id file cannot be read or written
     */
    public synchronized String get() {
        if (resolved == null) {
            resolved = configured.isEmpty() ? fromFile() : configured;
        }
        return resolved;
    }

    @SuppressWarnings("try") // the FileLock is held for the try block, never read
    private String fromFile() {
        try {
            String stored = contents();
            if (stored != null && GENERATED.matcher(stored).matches()) {
                return stored;
            }
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            String fresh = HexFormat.of().formatHex(randomBytes());
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                 FileLock ignored = channel.lock()) {
                channel.write(ByteBuffer.wrap((fresh + "\n").getBytes(StandardCharsets.US_ASCII)));
                channel.force(true);
                return fresh;
            } catch (FileAlreadyExistsException created) {
                return awaitWinner(fresh);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("The Lunixi wallet client instance id file cannot be read or written.", failure);
        }
    }

    /** Another start created the file first; an empty file is still being written, a malformed one is replaced. */
    private String awaitWinner(String fresh) throws IOException {
        for (int attempt = 0; attempt < WAIT_ATTEMPTS; attempt++) {
            String current = contents();
            if (current == null) {
                break;
            }
            if (GENERATED.matcher(current).matches()) {
                return current;
            }
            if (!current.isEmpty()) {
                return replace(fresh);
            }
            try {
                Thread.sleep(WAIT_STEP_MILLIS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while reading the client instance id.", interrupted);
            }
        }
        if ("".equals(contents())) {
            return replace(fresh);
        }
        throw new IOException("The client instance id file disappeared while it was being created.");
    }

    @SuppressWarnings("try") // the FileLock is held for the try block, never read
    private String replace(String fresh) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE);
             FileLock ignored = channel.lock()) {
            String current = read(channel);
            if (GENERATED.matcher(current).matches()) {
                return current;
            }
            channel.truncate(0);
            channel.write(ByteBuffer.wrap((fresh + "\n").getBytes(StandardCharsets.US_ASCII)), 0);
            channel.force(true);
            return fresh;
        }
    }

    @SuppressWarnings("try") // the FileLock is held for the try block, never read
    private String contents() throws IOException {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ);
             FileLock ignored = channel.lock(0, Long.MAX_VALUE, true)) {
            return read(channel);
        }
    }

    private static String read(FileChannel channel) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(256);
        channel.read(buffer, 0);
        buffer.flip();
        return StandardCharsets.US_ASCII.decode(buffer).toString().trim();
    }

    private static byte[] randomBytes() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return bytes;
    }
}
