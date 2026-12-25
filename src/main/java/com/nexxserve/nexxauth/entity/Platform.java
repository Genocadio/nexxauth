package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * A tenant / workspace, identified by a unique slug. Created by an account,
 * which becomes its first super user; others join through invitations.
 */
@Getter
@Setter
@Entity
@Table(name = "platforms")
public class Platform extends BaseEntity {

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "slug", nullable = false, unique = true, length = 100)
    private String slug;
}
