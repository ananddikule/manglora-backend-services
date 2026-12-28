package com.janmeterai.service.mangalora_services.serviceimpl;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class ClientPhotoService {
    private static final int MAX_BYTES = 512 * 1024;
    private final SecureRandom random = new SecureRandom();
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;

    public ClientPhotoService(JdbcTemplate db, TransactionTemplate transaction) {
        this.db = db;
        this.transaction = transaction;
    }

    public byte[] read(UUID user) {
        return db.query("SELECT photo FROM client_photos WHERE user_id=?",
                rows -> rows.next() ? rows.getBytes(1) : null,user);
    }

    public record Challenge(UUID id, String turn, boolean blinkFirst) {}

    // Android checks the movements locally. The server issues a one-time upload
    // permission, not proof of identity. Only the final portrait is transmitted.
    public Challenge challenge(UUID user, UUID session) {
        UUID id = UUID.randomUUID();
        int updated = db.update("""
                UPDATE device_sessions SET photo_challenge=?, photo_challenge_expires_at=?
                WHERE id=? AND user_id=? AND expires_at>CURRENT_TIMESTAMP
                """,id,Timestamp.from(Instant.now().plusSeconds(180)),session,user);
        if (updated != 1) throw new ResponseStatusException(UNAUTHORIZED);
        return new Challenge(id,random.nextBoolean() ? "LEFT" : "RIGHT",random.nextBoolean());
    }

    public void replace(UUID user, UUID session, UUID challenge, long length, InputStream input) throws IOException {
        // Never keep a database connection open while the client is sending bytes.
        if (length > MAX_BYTES) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        byte[] portrait = normalize(input.readNBytes(MAX_BYTES + 1));
        transaction.executeWithoutResult(status -> {
            int consumed = db.update("""
                    UPDATE device_sessions SET photo_challenge=NULL, photo_challenge_expires_at=NULL
                    WHERE id=? AND user_id=? AND photo_challenge=? AND photo_challenge_expires_at>CURRENT_TIMESTAMP
                    AND expires_at>CURRENT_TIMESTAMP
                    """,session,user,challenge);
            if (consumed != 1) throw new ResponseStatusException(CONFLICT,"Please retake the photo");
            int inserted = db.update("INSERT INTO client_photos(user_id,photo) VALUES(?,?) ON CONFLICT DO NOTHING",
                    user,portrait);
            if (inserted == 0) db.update("UPDATE client_photos SET photo=?,updated_at=CURRENT_TIMESTAMP WHERE user_id=?",
                    portrait,user);
        });
    }

    private static byte[] normalize(byte[] bytes) throws IOException {
        int size = bytes.length;
        if (size > MAX_BYTES) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        if (size < 4 || bytes[0] != (byte)0xff || bytes[1] != (byte)0xd8
                || bytes[size-2] != (byte)0xff || bytes[size-1] != (byte)0xd9)
            throw new ResponseStatusException(BAD_REQUEST,"Invalid JPEG");
        var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
        BufferedImage decoded;
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input,true,true);
            int width = reader.getWidth(0);
            if (width < 160 || width > 1024 || width != reader.getHeight(0))
                throw new ResponseStatusException(BAD_REQUEST,"Expected a square portrait of 160 to 1024 pixels");
            decoded = reader.read(0);
        } catch (IOException | IllegalArgumentException malformed) {
            throw new ResponseStatusException(BAD_REQUEST,"Invalid JPEG");
        } finally {
            reader.dispose();
        }
        // Re-encode only the pixels, discarding any source metadata (including EXIF/GPS).
        var clean = new BufferedImage(decoded.getWidth(),decoded.getHeight(),BufferedImage.TYPE_INT_RGB);
        var graphics = clean.createGraphics();
        try {
            graphics.drawImage(decoded,0,0,null);
        } finally {
            graphics.dispose();
            decoded.flush();
        }
        var result = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(result)) {
            if (!ImageIO.write(clean,"jpeg",output)) throw new IOException("No JPEG encoder");
        } finally {
            clean.flush();
        }
        if (result.size() > MAX_BYTES) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return result.toByteArray();
    }
}
