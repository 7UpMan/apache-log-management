package com.s4apps.logpipe.model;

import jakarta.persistence.*;

@Entity
@Table(name = "DeleteMethods")
public class DeleteMethod {

    @Id
    @Column(name = "method", length = 32, nullable = false)
    private String method;

    @Column(name = "description", length = 200)
    private String description;

    // Getters and setters can be added if you want them generated.
}
