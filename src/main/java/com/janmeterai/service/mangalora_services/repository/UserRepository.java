package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.UserEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<UserEntity> findLockedById(UUID id);

    @org.springframework.data.jpa.repository.Query("""
        select new com.janmeterai.service.mangalora_services.model.Account(
            u.id,u.username,u.fullName,u.mobile,u.email,u.role,u.active)
        from UserEntity u where :clients is null or
            (:clients = true and u.role = :clientRole) or
            (:clients = false and u.role <> :clientRole)
        order by u.username
        """)
    java.util.List<com.janmeterai.service.mangalora_services.model.Account> directory(
        @org.springframework.data.repository.query.Param("clients") Boolean clients,
        @org.springframework.data.repository.query.Param("clientRole") com.janmeterai.service.shared.UserRole clientRole);
    Optional<UserEntity> findByUsername(String username);
    Optional<UserEntity> findByEmail(String email);
    java.util.List<UserEntity> findAllByUsernameOrMobileIn(String username, java.util.Collection<String> numbers);
    boolean existsByMobileIn(java.util.Collection<String> numbers);
}
