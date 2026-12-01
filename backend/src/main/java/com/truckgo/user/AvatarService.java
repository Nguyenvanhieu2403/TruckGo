package com.truckgo.user;

import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.document.DocumentProperties;
import com.truckgo.security.AuthenticatedUser;
import com.truckgo.storage.ImageUpload;
import com.truckgo.storage.StorageDeletionQueue;
import com.truckgo.storage.StorageDeletionTask;
import com.truckgo.storage.StorageService;
import com.truckgo.user.dto.UserResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Profile photos. Anyone signed in may see a driver's photo (customers see who is coming); other users' photos are
 * visible to themselves and admins only. Stored privately and streamed by the API.
 */
@Service
public class AvatarService {
    public record Content(String contentType, InputStream stream) { }

    private final UserRepository users;
    private final StorageService storage;
    private final StorageDeletionQueue deletions;
    private final DocumentProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AvatarService(UserRepository users, StorageService storage, StorageDeletionQueue deletions, DocumentProperties properties,
                         PlatformTransactionManager transactions, Clock clock) {
        this.users = users;
        this.storage = storage;
        this.deletions = deletions;
        this.properties = properties;
        this.tx = new TransactionTemplate(transactions);
        this.clock = clock;
    }

    public UserResponse upload(UUID userId, MultipartFile file) {
        ImageUpload.Stored stored = ImageUpload.store(storage, file, properties.avatarMaxSize(), properties.allowedTypes(),
                ext -> "users/" + userId + "/avatar-" + UUID.randomUUID() + "." + ext);
        try {
            return tx.execute(s -> {
                User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
                String previous = user.changeAvatar(stored.key(), stored.contentType(), clock.instant());
                if (previous != null) deletions.enqueue(List.of(previous), StorageDeletionTask.Reason.AVATAR_REPLACED, null);
                return UserResponse.from(users.saveAndFlush(user));
            });
        } catch (RuntimeException ex) {
            deletions.compensate(stored.key(), null);
            throw ex;
        }
    }

    @Transactional
    public UserResponse remove(UUID userId) {
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
        String previous = user.changeAvatar(null, null, clock.instant());
        if (previous != null) deletions.enqueue(List.of(previous), StorageDeletionTask.Reason.AVATAR_REPLACED, null);
        return UserResponse.from(users.saveAndFlush(user));
    }

    @Transactional(readOnly = true)
    public Content open(AuthenticatedUser viewer, UUID userId) {
        User user = users.findById(userId).filter(u -> u.getAvatarKey() != null)
                .filter(u -> u.getId().equals(viewer.id()) || viewer.role() == UserRole.ADMIN || u.getRole() == UserRole.DRIVER)
                .orElseThrow(() -> new ResourceNotFoundException("Không có ảnh đại diện"));
        return new Content(user.getAvatarContentType(), storage.get(user.getAvatarKey()));
    }
}
