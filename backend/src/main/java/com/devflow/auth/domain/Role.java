package com.devflow.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Global (application-wide) role. Workspace permissions are separate: see WorkspaceRole. */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "roles")
public class Role {

    public static final String USER = "ROLE_USER";
    public static final String ADMIN = "ROLE_ADMIN";

    @Id
    private Short id;

    @Column(nullable = false, unique = true)
    private String name;
}
