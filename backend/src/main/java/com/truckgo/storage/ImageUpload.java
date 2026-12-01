package com.truckgo.storage;

import com.truckgo.common.exception.FieldErrorException;
import com.truckgo.shipment.ImageTypeDetector;
import org.springframework.http.HttpStatus;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Validates an uploaded image by content (magic bytes; the client's name and Content-Type are ignored) and streams it
 * to object storage under a key built by the caller from the detected extension.
 */
public final class ImageUpload {
    private static final int HEADER_BYTES = 16;

    private ImageUpload() { }

    public record Stored(String key, String contentType, long size, String fileName) { }

    public static Stored store(StorageService storage, MultipartFile file, DataSize maxSize, List<String> allowedTypes, Function<String, String> keyForExtension) {
        if (file == null || file.isEmpty()) throw FieldErrorException.invalid("file", "Tệp rỗng");
        if (file.getSize() > maxSize.toBytes())
            throw new FieldErrorException(HttpStatus.PAYLOAD_TOO_LARGE, "Tệp vượt quá dung lượng cho phép", Map.of("file", "Ảnh tối đa " + maxSize.toMegabytes() + " MB"));
        try (InputStream in = new BufferedInputStream(file.getInputStream(), HEADER_BYTES * 2)) {
            in.mark(HEADER_BYTES);
            byte[] head = in.readNBytes(HEADER_BYTES);
            in.reset();
            ImageTypeDetector.ImageType type = ImageTypeDetector.detect(head).filter(t -> allowedTypes.contains(t.mimeType()))
                    .orElseThrow(() -> new FieldErrorException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Định dạng tệp không được hỗ trợ",
                            Map.of("file", "Chỉ chấp nhận ảnh JPEG, PNG hoặc WebP")));
            String key = keyForExtension.apply(type.extension());
            storage.put(key, in, file.getSize(), type.mimeType());
            return new Stored(key, type.mimeType(), file.getSize(), displayName(file.getOriginalFilename(), "anh." + type.extension()));
        } catch (IOException ex) {
            throw FieldErrorException.invalid("file", "Không đọc được tệp tải lên");
        }
    }

    /** Display-only name: base name, no control characters or path separators, at most 255 chars. Never used as a path. */
    public static String displayName(String original, String fallback) {
        String name = original == null ? "" : original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        name = Normalizer.normalize(name, Normalizer.Form.NFC).replaceAll("[\\p{Cntrl}\"<>|*?:]", "").trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) name = fallback;
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }
}
