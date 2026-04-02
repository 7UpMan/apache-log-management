package com.s4apps.logpipe.model;

import jakarta.persistence.*;

@Entity
@Table(name = "DeleteIps")
public class DeleteIp {

    @Id
    @Column(name = "ip", length = 32, nullable = false)
    private String ip;

    @Column(name = "description", length = 200)
    private String description;

    // Getters and setters can be generated if you'd like.
}
