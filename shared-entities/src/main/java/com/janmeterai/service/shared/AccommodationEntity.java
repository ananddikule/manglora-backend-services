package com.janmeterai.service.shared;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "accommodation_profiles")
public class AccommodationEntity {
    @Id private UUID id;
    @Version private Long version;
    @Column(nullable = false, updatable = false)
    private boolean demo;
    @Column(name = "profile_data", nullable = false, columnDefinition = "text")
    private String data;

    protected AccommodationEntity() {}
    public AccommodationEntity(UUID id, String data) {
        this.id = id;
        this.data = data;
    }
    public UUID getId() { return id; }
    public Long getVersion() { return version; }
    public boolean isDemo() { return demo; }
    public String getData() { return data; }
    public void update(String data) { this.data = data; }
}
