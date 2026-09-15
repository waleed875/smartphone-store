package com.smartphonestore.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "permissions")
public class Permission {
    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 100)
    private String code;

    @Column(name = "name_ar", nullable = false, length = 160)
    private String nameAr;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Permission() {}

    public Permission(String code, String nameAr) {
        this.id = UUID.randomUUID();
        this.code = code;
        this.nameAr = nameAr;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getNameAr() { return nameAr; }
}
