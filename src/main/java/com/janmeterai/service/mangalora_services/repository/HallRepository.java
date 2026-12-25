package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.HallEntity;
import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HallRepository extends JpaRepository<HallEntity, UUID> {
    interface Revision {
        UUID getId();
        Long getVersion();
    }

    @Query("select h.id as id, h.version as version from HallEntity h order by h.id")
    List<Revision> revisions();
}
