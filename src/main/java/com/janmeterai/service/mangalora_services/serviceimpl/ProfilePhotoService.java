package com.janmeterai.service.mangalora_services.serviceimpl;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class ProfilePhotoService {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_EDGE = 8192;
    private static final long MAX_PIXELS = 16_000_000;
    private static final int MAX_CACHE_BYTES = 16 * 1024 * 1024;
    private static final int MAX_CACHE_ENTRIES = 256;
    private record Thumbnail(UUID id, int edge) {}
    private final LinkedHashMap<Thumbnail,byte[]> thumbnails = new LinkedHashMap<>(32,0.75f,true);
    private int cachedBytes;
    // Coalesce requests for the same thumbnail and bound the number of simultaneous decodes.
    private final Object[] resizeLocks = Stream.generate(Object::new).limit(8).toArray();
    private final JdbcTemplate db;
    private final PublicProfileService profiles;

    public ProfilePhotoService(JdbcTemplate db, PublicProfileService profiles) {
        this.db = db;
        this.profiles = profiles;
    }

    // The Android editor may upload an image before the initial profile is saved.
    // Only a published, matching album reference makes it visible to customers.
    public UUID upload(String category, UUID profileId, long length, InputStream input) throws IOException {
        String service = ExploreService.serviceKey(category);
        if (length>MAX_BYTES) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        byte[] bytes = input.readNBytes(MAX_BYTES+1);
        if (bytes.length>MAX_BYTES) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        validateJpeg(bytes);
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO profile_photos(id,service,profile_id,photo) VALUES(?,?,?,?)",
                id,service,profileId,bytes);
        return id;
    }

    private static void validateJpeg(byte[] bytes) {
        int n=bytes.length;
        if (n<4 || bytes[0]!=(byte)0xff || bytes[1]!=(byte)0xd8 ||
                bytes[n-2]!=(byte)0xff || bytes[n-1]!=(byte)0xd9)
            throw new ResponseStatusException(BAD_REQUEST,"Invalid JPEG");
        var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
        try (var image = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(image,true,true);
            int width = reader.getWidth(0), height = reader.getHeight(0);
            if (width<1 || height<1 || width>MAX_EDGE || height>MAX_EDGE || (long)width*height>MAX_PIXELS)
                throw new ResponseStatusException(CONTENT_TOO_LARGE,"Unsupported image dimensions");
            // Decode through the image stream without allocating a full-resolution raster.
            int sample = Math.max(1,Math.max(width,height)/512);
            var parameters = reader.getDefaultReadParam();
            parameters.setSourceSubsampling(sample,sample,0,0);
            reader.read(0,parameters).flush();
        } catch (IOException | IllegalArgumentException malformed) {
            throw new ResponseStatusException(BAD_REQUEST,"Invalid JPEG");
        } finally {
            reader.dispose();
        }
    }

    private record Owner(String service, UUID profile) {}

    public byte[] read(UUID photoId, boolean staff, UUID provider, String size) {
        int edge = size==null ? 0 : switch (size) {
            case "320" -> 320;
            case "768" -> 768;
            default -> throw new ResponseStatusException(BAD_REQUEST,"Size must be 320 or 768");
        };
        Owner owner = db.query("SELECT service,profile_id FROM profile_photos WHERE id=?",
                row -> row.next() ? new Owner(row.getString("service"),row.getObject("profile_id",UUID.class)) : null,
                photoId);
        if (owner==null || !staff && !linked(owner,provider) && !published(owner,photoId))
            throw new ResponseStatusException(NOT_FOUND);
        // Photo IDs are immutable, but permissions can change even on a cache hit.
        if (edge==0) return original(photoId);
        Thumbnail key = new Thumbnail(photoId,edge);
        byte[] cached = lookup(key);
        if (cached!=null) return cached;
        // Keep the database connection free while waiting and scaling.
        synchronized (resizeLocks[Math.floorMod(key.hashCode(),resizeLocks.length)]) {
            cached = lookup(key);
            if (cached!=null) return cached;
            byte[] bytes = thumbnail(original(photoId),edge);
            remember(key,bytes);
            return bytes;
        }
    }

    private byte[] original(UUID photoId) {
        return db.queryForObject("SELECT photo FROM profile_photos WHERE id=?",byte[].class,photoId);
    }

    private synchronized byte[] lookup(Thumbnail key) {
        return thumbnails.get(key);
    }

    private synchronized void remember(Thumbnail key, byte[] bytes) {
        thumbnails.put(key,bytes);
        cachedBytes+=bytes.length;
        var oldest = thumbnails.values().iterator();
        while (cachedBytes>MAX_CACHE_BYTES || thumbnails.size()>MAX_CACHE_ENTRIES) {
            cachedBytes-=oldest.next().length;
            oldest.remove();
        }
    }

    private static byte[] thumbnail(byte[] bytes, int edge) {
        var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
        try (var image = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(image,true,true);
            int width=reader.getWidth(0), height=reader.getHeight(0);
            int longest=Math.max(width,height);
            if (longest<=edge) return bytes;

            // Subsample large uploads before interpolating to the precise display size.
            int sample=Math.max(1,longest/edge);
            var parameters=reader.getDefaultReadParam();
            parameters.setSourceSubsampling(sample,sample,0,0);
            var source=reader.read(0,parameters);
            int w=Math.max(1,(int)Math.round((double)width*edge/longest));
            int h=Math.max(1,(int)Math.round((double)height*edge/longest));
            var scaled=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            var graphics=scaled.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                graphics.drawImage(source,0,0,w,h,null);
            } finally {
                graphics.dispose();
                source.flush();
            }
            var output=new ByteArrayOutputStream();
            try (var stream=new MemoryCacheImageOutputStream(output)) {
                if (!ImageIO.write(scaled,"jpeg",stream)) throw new IOException("No JPEG encoder");
            }
            return output.toByteArray();
        } catch (IOException e) {
            throw new ResponseStatusException(INTERNAL_SERVER_ERROR,"Could not resize photo",e);
        } finally {
            reader.dispose();
        }
    }

    private boolean linked(Owner owner, UUID provider) {
        return provider!=null && Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM provider_links WHERE service=? AND profile_id=? AND user_id=?)
                """,Boolean.class,owner.service(),owner.profile(),provider));
    }

    private boolean published(Owner owner, UUID photoId) {
        var data = profiles.profile(owner.service(),owner.profile()).data();
        String ref = "photo:"+photoId;
        return data.images().contains(ref) || data.albums().values().stream().anyMatch(values -> values.contains(ref));
    }
}
