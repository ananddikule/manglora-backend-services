package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.DjSoundEntity;
import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DjSoundRepository extends JpaRepository<DjSoundEntity, UUID> {
    interface Revision {
        UUID getId();
        Long getVersion();
    }

    @Query("select h.id as id, h.version as version from DjSoundEntity h order by h.id")
    List<Revision> revisions();
}
